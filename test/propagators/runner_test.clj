(ns propagators.runner-test
  (:require [clojure.test :refer [deftest is testing]]
            [propagators.experimental.runner.compound-chain :as chain]
            [propagators.graph :as graph]
            [propagators.helpers.task-queue :as tq]
            [propagators.ids :as ids]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.network-patch :as patch]
            [propagators.compiler-2.runtime.declaration-effects :as effects]
            [propagators.propagator :as prop]
            [propagators.relationship :as relationship]
            [propagators.runner :as runner]))

(deftest queue-preserves-printed-order-without-printing-node-ids
  (let [id (fn [hi lo] (ids/->NodeId (java.util.UUID. hi lo)))
        a (id 0 0) b (id 0 Long/MIN_VALUE) c (id Long/MIN_VALUE 0)
        d (id -1 -1)
        batch #{a b c d (id 0 Long/MAX_VALUE) (id Long/MAX_VALUE 0)}
        expected (sort-by pr-str batch)
        mixed (conj batch (into {} a) (assoc b :tag 1))
        order #(vec (:task-queue/q (tq/into-queue %)))]
    (with-redefs [pr-str (fn [& _] (throw (AssertionError. "printed a node ID")))]
      (is (= expected (order batch)))
      (is (= [d a b] (order [d a d b])))
      (is (= [c] (order #{c})))
      (is (= [] (order #{}))))
    (is (= (sort-by pr-str mixed) (order mixed)))))

(defn- completed
  [execution]
  (runner/completed-network execution))

(deftest relationship-store-indexes-both-directions-idempotently
  (let [parent-key (relationship/node-key [:outer] :parent)
        child-key (relationship/node-key [:outer [:cell :nested]] :child)
        store (-> relationship/empty-relationship
                  (relationship/relate parent-key child-key)
                  (relationship/relate parent-key child-key))]
    (is (= #{child-key}
           (relationship/children store parent-key)))
    (is (= #{parent-key}
           (relationship/parents store child-key)))))

(defn- propagator-for-output
  [network output-id expected-name]
  (some
   (fn [[id entry]]
     (when (and (prop/prop? entry)
                (= expected-name (prop/prop-name entry))
                (contains? (graph/node-output-ids
                            (graph/get-node (net/net-graph network) id))
                           output-id))
       id))
   (net/net-env network)))

(defn- nested-propagator-name
  [outer-network [network-path node-id]]
  (let [[_ [_ collection-id]] network-path
        nested-network (net/network-cell-value outer-network collection-id)
        entry (net/network-env-lookup nested-network node-id)]
    (when (prop/prop? entry)
      (prop/prop-name entry))))

(deftest runner-reaches-quiescence-and-records-compound-ancestry
  (let [built (chain/build-vanilla-chain 1)
        execution (runner/run-network (:tasks built) (:network built))
        final-network (completed execution)
        parent-id (propagator-for-output
                   (:network built)
                   (:output built)
                   [:compound-object/network-slot :car])
        parent-key (relationship/node-key [:outer] parent-id)
        children (relationship/children
                  (net/net-relationship final-network)
                  parent-key)
        child-names (set (keep #(nested-propagator-name final-network %)
                               children))]
    (is (= :completed (:status execution)))
    (is (= (net/network-cell-value final-network (:input built))
           (net/network-cell-value final-network (:output built))))
    (is (some? parent-id))
    (is (contains? child-names
                   [:compound-object/slot-sync :car :to-canonical]))
    (is (contains? child-names
                   [:compound-object/slot-sync :car :from-canonical]))
    (doseq [child children]
      (is (= #{parent-key}
             (relationship/parents
              (net/net-relationship final-network)
              child))))))

(deftest ordinary-update-creates-no-spawn-relationships
  (let [built (chain/build-vanilla-chain 3)
        settled (completed
                 (runner/run-network (:tasks built) (:network built)))
        [seeded tasks] (nb/seed-cell! settled
                                      tq/empty-queue
                                      (:input built)
                                      30)
        execution (runner/run-network tasks seeded)
        final-network (completed execution)]
    (is (= 30
           (net/network-cell-value final-network (:output built))))
    (is (= (net/net-relationship settled)
           (net/net-relationship final-network)))))

(deftest shared-ports-retain-positional-arguments-and-reverse-links
  (let [[a b p] (repeatedly 3 ids/new-node-id)
        inputs [a b a] outputs [b a]
        install (prop/construct-propagator p 'ports (fn [ins outs _] [ins outs]) inputs outputs)
        base (nb/install-cells [a b])
        [_ wired] (install base)
        activate (prop/prop-f (net/network-env-lookup wired p))]
    (is (= [inputs outputs] (activate nil nil wired)))
    (is (= (graph/node #{a b} #{a b}) (graph/get-node (net/net-graph wired) p)))
    (doseq [id [a b]]
      (is (= (graph/node #{p} #{p}) (graph/get-node (net/net-graph wired) id)))
      (is (= (graph/blank-node) (graph/get-node (net/net-graph base) id))))
    (is (= (net/net-graph wired) (net/net-graph (second (install wired)))))))

(deftest warmed-runner-observes-current-var-root
  (let [g net/empty-net]
    (is (= g (nb/run-propagators g [])))
    (with-redefs [runner/run-network (fn [_ n] {:status :completed :network (assoc n ::seen true)})]
      (is (::seen (nb/run-propagators g []))))
    (is (= g (nb/run-propagators g [])))))

(deftest nested-activation-retains-per-channel-order
  (let [a (patch/declare-cell :a)
        b (patch/declare-cell :b)
        x {:id :a :value 1}
        y {:id :b :value 2}
        z {:id :b :value 3}]
    (is (= {:effects [a b a] :messages [x y z x]}
           (patch/normalize-activation-return
            [x [a nil (list {:effects (list b) :messages [y z]})] [a x]])))
    (is (= {:effects [] :messages []}
           (patch/normalize-activation-return [nil [] {:messages nil}])))
    (is (thrown? clojure.lang.ExceptionInfo (patch/normalize-activation-return [a [42]])))))

(deftest declaration-buffer-isolates-forks-and-suppresses-duplicates
  (let [id (ids/new-node-id)
        first-name (patch/bind-name :scope 'x id)
        new-name (patch/bind-name :scope 'x (ids/new-node-id))
        start (effects/begin net/empty-net)
        bound (effects/emit-effect start first-name)
        rebound (effects/emit-effect bound new-name)]
    (is (= [] (:effects (effects/result start))))
    (is (= [first-name] (:effects (effects/result bound))))
    (is (identical? bound (effects/emit-effect bound first-name)))
    (is (= [first-name new-name] (:effects (effects/result rebound))))
    (is (= net/empty-net (effects/discard rebound)))))
