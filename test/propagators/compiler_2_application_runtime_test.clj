(ns propagators.compiler-2-application-runtime-test
  (:require [clojure.test :refer [deftest is testing]]
            [propagators.cells.value :as value]
            [propagators.compiler-2.runtime.application :as application]
            [propagators.compiler-2.runtime.declaration-effects :as effects]
            [propagators.core :as core]
            [propagators.gur :as gur]
            [propagators.ids :as ids]
            [propagators.message :refer [message]]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.propagator :as prop]))

(defn- increment-installer
  [network argument-ids result-id _context-id]
  (let [[argument-id] argument-ids
        prepared (reduce nb/ensure-cell network [argument-id result-id])
        [prop-id installed]
        (((prop/concrete-primitive-propagator :test/increment inc)
          argument-id
          result-id)
         prepared)]
    [installed [prop-id] result-id]))

(defn- test-callable
  []
  (application/primitive-callable
   :test/increment
   (gur/stable-node-id [:test :increment-declaration])
   increment-installer
   {:name :test/increment}))

(defn- installed-application
  []
  (let [operator-id (ids/new-node-id)
        argument-id (ids/new-node-id)
        context-id (ids/new-node-id)
        result-id (ids/new-node-id)
        base (reduce nb/ensure-cell net/empty-net
                     [operator-id argument-id context-id result-id])
        [state _binding]
        (application/install-application
         {:net base
          :props []
          :context-id context-id
          :application/app-id [:test :application]}
         operator-id
         [argument-id]
         result-id)]
    {:state state
     :operator-id operator-id
     :argument-id argument-id
     :result-id result-id}))

(defn- seed-and-run
  [network id candidate]
  (let [[tasks seeded]
        (core/eval-cell id (message id candidate) network)]
    (nb/run-propagators seeded tasks)))

(defn- prop-count
  [network]
  (count (filter prop/prop? (vals (net/net-env network)))))

(deftest application-protocol-declares-flat-topology
  (let [{:keys [state operator-id argument-id result-id]}
        (installed-application)
        initial
        (nb/run-propagators (:net state) (:props state))
        with-operator
        (seed-and-run initial operator-id (test-callable))
        complete
        (seed-and-run with-operator argument-id 4)
        name-bindings
        (get (net/network-dict-entry complete gur/name-bindings-key)
             application/application-name-scope)]
    (is (= 5 (net/network-cell-strongest complete result-id)))
    (is (= 1 (count (:props state))))
    (is (contains? name-bindings [:test :application]))))

(deftest application-waits-for-late-operator-and-argument
  (let [{:keys [state operator-id argument-id result-id]}
        (installed-application)
        initial
        (nb/run-propagators (:net state) (:props state))
        with-argument
        (seed-and-run initial argument-id 8)
        complete
        (seed-and-run with-argument operator-id (test-callable))]
    (is (= value/nothing
           (net/network-cell-strongest initial result-id)))
    (is (= value/nothing
           (net/network-cell-strongest with-argument result-id)))
    (is (= 9 (net/network-cell-strongest complete result-id)))))

(deftest contradictory-operator-waits-without-special-policy
  (let [{:keys [state operator-id result-id]}
        (installed-application)
        initial
        (nb/run-propagators (:net state) (:props state))
        contradicted
        (seed-and-run initial operator-id value/contradiction)]
    (is (= value/nothing
           (net/network-cell-strongest contradicted result-id)))))

(deftest equivalent-reactivation-does-not-grow-topology
  (let [{:keys [state operator-id argument-id]}
        (installed-application)
        initial
        (nb/run-propagators (:net state) (:props state))
        with-operator
        (seed-and-run initial operator-id (test-callable))
        complete
        (seed-and-run with-operator argument-id 3)
        reactivated
        (nb/run-propagators complete (:props state))]
    (is (= (prop-count complete) (prop-count reactivated)))))

(deftest primitive-application-keeps-the-reflected-argument-without-local-copies
  (let [{:keys [state operator-id argument-id result-id]} (installed-application)
        network (-> (nb/run-propagators (:net state) (:props state))
                    (seed-and-run operator-id (test-callable))
                    (seed-and-run argument-id 7))
        topology (application/application-topology-for-result network result-id)
        names (for [[_ entry] (net/net-env network) :when (prop/prop? entry)]
                (prop/prop-name entry))]
    (is (= 8 (net/network-cell-strongest network result-id)))
    (is (= operator-id (:operator-id topology)))
    (is (= [argument-id] (:argument-ids topology)))
    (is (not-any? #{(application/boundary-name (:application-id topology) :inbound 0)
                    (application/boundary-name (:application-id topology) :outbound [:argument 0])}
                  names))))

(deftest application-is-reflective-during-closure-compilation
  (let [[op arg context out] (repeatedly 4 ids/new-node-id)
        base (reduce nb/ensure-cell net/empty-net [op arg context out])
        view (net/update-net-dict-entry (effects/begin base) effects/buffer-key
                                        assoc :defer-lexical-slots? true)
        [state _] (application/install-application
                   {:net view :context-id context :props [] :application/app-id [:test :nested]}
                   op [arg arg] out)
        installed (:net state)
        topology (application/application-topology installed (peek (:applications state)))
        id (peek (:props state))]
    (is (= [arg arg] (:argument-ids topology)))
    (is (= out (:result-id topology)))
    (is (= context (:context-id topology)))
    (is (= op (:operator-id topology)))
    (is (prop/prop? (net/network-env-lookup installed id)))
    (is (contains? (net/net-graph installed) id))
    (is (nil? (net/network-env-lookup view id)))
    (is (= 1 (count (filter #(= :network/declare-propagator (:op %))
                            (:effects (effects/result installed))))))))

(deftest reflective-closure-view-reacts-to-late-writes-on-independent-forks
  (let [[op arg context out] (repeatedly 4 ids/new-node-id)
        base (reduce nb/ensure-cell net/empty-net [op arg context out])
        view (net/update-net-dict-entry (effects/begin base) effects/buffer-key
                                        assoc :defer-lexical-slots? true)
        [state _] (application/install-application
                   {:net view :context-id context :props [] :application/app-id [:test :fork]}
                   op [arg] out)
        installed (:net state)
        id (peek (:props state))
        left (-> installed
                 (seed-and-run op (test-callable))
                 (seed-and-run arg 4))
        right (-> installed
                  (seed-and-run arg 8)
                  (seed-and-run op (test-callable)))]
    (is (contains? (:outputs (get (net/net-graph installed) op)) id))
    (is (contains? (:outputs (get (net/net-graph installed) arg)) id))
    (is (= 5 (net/network-cell-strongest left out)))
    (is (= 9 (net/network-cell-strongest right out)))
    (is (value/nothing? (net/network-cell-strongest installed out)))
    (is (value/nothing? (net/network-cell-strongest installed op)))
    (is (value/nothing? (net/network-cell-strongest installed arg)))
    (is (nil? (net/network-env-lookup view id)))))
