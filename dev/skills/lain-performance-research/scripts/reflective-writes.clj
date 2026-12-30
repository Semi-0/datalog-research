;; Run with the compiler and test directories on the classpath.
;; The synthetic read-only snapshot is a negative control.
(require '[propagators.compiler-2-application-runtime-test :as test]
         '[propagators.network :as n]
         '[propagators.compiler-2.runtime.declaration-effects :as ef]
         '[propagators.compiler-2.runtime.application :as app]
         '[propagators.gur :as gur]
         '[propagators.ids :as ids]
         '[propagators.network-builder :as nb]
         '[propagators.propagator :as p]
         '[propagators.cells.value :as value]
         '[propagators.core :as core])

(defn inspect [net op arg out key id]
  (let [write @#'test/seed-and-run
        f (@#'test/test-callable)
        left (-> net (write op f) (write arg 4))
        right (-> net (write arg 8) (write op f))]
    {:arguments (= [arg] (:argument-ids (app/application-topology net key)))
     :propagator (boolean (p/prop? (n/network-env-lookup net id)))
     :node (contains? (n/net-graph net) id)
     :neighbors (every? #(contains? (:outputs (get (n/net-graph net) %)) id) [arg op])
     :results (mapv #(n/network-cell-strongest % out) [left right])
     :unchanged (every? #(value/nothing? (n/network-cell-strongest net %)) [op arg out])}))

(try
  (let [[op arg ctx out] (repeatedly 4 ids/new-node-id)
        base (reduce nb/ensure-cell n/empty-net [op arg ctx out])
        view (n/update-net-dict-entry (ef/begin base) ef/buffer-key assoc :defer-lexical-slots? true)
        [state _] (app/install-application {:net view :context-id ctx :props [] :application/app-id [:test :fork]} op [arg] out)
        id (peek (:props state))
        probe #(inspect % op arg out (peek (:applications state)) id)
        actual (:net state)
        buf (n/network-dict-entry actual ef/buffer-key)
        decl (first (filter #(and (= id (:id %)) (= :network/declare-propagator (:op %))) (:effects buf)))
        partial-view (-> view
                         (n/assoc-net-dict-entry gur/name-bindings-key (:names buf))
                         (n/assoc-net-prop id (p/prop (:name decl) (:activate decl)))
                         (n/assoc-net-node id {:inputs (set (:inputs decl)) :outputs (set (:outputs decl))}))
        oracle (probe (second (core/eval-effects (:effects buf) view)))
        partial-result (probe partial-view)
        observed (probe actual)]
    (prn :negative-control partial-result :oracle oracle :observed observed)
    (assert (= [5 9] (:results oracle)))
    (assert (every? true? (vals (dissoc oracle :results))))
    (assert (every? true? (vals (dissoc partial-result :results :neighbors))))
    (assert (and (not (:neighbors partial-result)) (every? value/nothing? (:results partial-result))))
    (assert (= oracle observed)))
  (finally (when-not (= "verify" (first *command-line-args*)) (shutdown-agents))))
