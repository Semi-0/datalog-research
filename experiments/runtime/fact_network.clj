(ns experiments.runtime.fact-network
  "Small executable relations over Lain cells. No global Var replacements."
  (:require [propagators.cell-evaluator :as ce]
            [propagators.cells.value :as value]
            [propagators.datastructures.layered-value :as datum]
            [propagators.datastructures.support-collection :as support]
            [propagators.graph :as graph]
            [propagators.ids :as ids]
            [propagators.message :refer [message]]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.propagator :as prop]
            [propagators.relationship :as rel]
            [propagators.runner :as runner]
            [propagators.runner-constructor :as rc]
            [propagators.semantic-trace.logic :as logic]
            [propagators.stdlib.observation :as obs]))

;; Both backends use exactly these kernels. Arithmetic here is limited to
;; ordinary numeric values. Only copy is used for supported observations.
(defn binary [f]
  (prop/concrete-propagator
   (fn [[a b] [out] n]
     [(message out (f (net/network-cell-strongest n a)
                      (net/network-cell-strongest n b)))])))

(defn rows [n] (net/network-dict-entry n ::rules))

(defn reachable? [n from to]
  ;; Nonempty paths only. Visit each cell once, even in a feedback loop.
  (let [rules (rows n) g (:graph n)]
    (loop [stack [from] seen #{}]
      (if-let [cell (peek stack)]
        (if (contains? seen cell)
          (recur (pop stack) seen)
          (let [next-stack (reduce (fn [acc p]
                                     (let [targets (if rules (nth (rules p) 2) (:outputs (g p)))]
                                       (if (some #{to} targets) (reduced true) (into acc targets))))
                                   (pop stack) (:outputs (g cell)))]
            (if (true? next-stack) true (recur next-stack (conj seen cell)))))
        false))))

(def inspect-activation
  (prop/concrete-propagator
   (fn [[source target] [out] n]
     [(message out (reachable? n (net/network-cell-strongest n source)
                               (net/network-cell-strongest n target)))])))

(def kernels {:add (binary +) :sub (binary -) :mul (binary *) :copy obs/activation
              :reachable? inspect-activation})

;; Each row is keyed by propagator ID. Vectors preserve port order and
;; repetition. Cell adjacency is the index the existing FIFO evaluator needs.
(defn index-rule [g id [_ ins outs]]
  (let [g (reduce #(update %1 %2 graph/with-input id) g outs)]
    (reduce #(update %1 %2 graph/with-output id) g ins)))

(defn facts [cells rules]
  (let [n (nb/install-cells cells)]
    (-> n
        (net/net-with-graph (reduce-kv index-rule (:graph n) rules))
        (net/assoc-net-dict-entry ::rules rules))))

(defn install [n id [op ins outs]]
  (net/install-net n (prop/construct-propagator id op (kernels op) ins outs)))

(defn expanded [cells rules]
  (reduce-kv install (nb/install-cells cells) rules))

(defn expand [n]
  ;; Restore ordinary records with the same IDs and cell contents.
  (let [out (expanded (keys (:env n)) (rows n))]
    (net/net-with-env out (merge (:env out) (:env n)))))

(defn dispatch [id n {:keys [success fail]}]
  (try
    (let [[op ins outs] (get (rows n) id)
          activate (or (kernels op) (throw (ex-info "Unknown fact" {:id id :op op})))]
      (success {:emitter (rel/node-key [:outer] id)
                :activation-result (activate ins outs n)} n))
    (catch Throwable t (fail t))))

(defn fact-iterator []
  (rc/network-iterator-constructor runner/fifo-task-policy dispatch runner/evaluate-patches))

(defn drain [n tasks]
  (binding [runner/*iterator-factory* (if (rows n) fact-iterator runner/network-iterator)]
    (runner/completed-network (runner/run-network tasks n))))

(defn feed [n messages]
  (let [[tasks updated] (ce/evaluate-all messages n)]
    (drain updated tasks)))

(defn edit [n id [op ins outs :as row]]
  ;; Edit a pending rule. Existing messages remain facts. This does not
  ;; retract past outputs or implement general incremental recompilation.
  (let [rules (rows n) [_ prev-in prev-out] (get rules id)]
    (assert (and (contains? rules id) (kernels op)
                 (= (count ins) (if (= op :copy) 1 2)) (= 1 (count outs))
                 (every? #(contains? (:env n) %) (concat ins outs))))
    (let [g (reduce #(update-in %1 [%2 :outputs] disj id) (:graph n) prev-in)
          g (reduce #(update-in %1 [%2 :inputs] disj id) g prev-out)]
      (-> n
          (net/net-with-graph (index-rule g id row))
          (net/assoc-net-dict-entry ::rules (assoc rules id row))))))

;; Port tuples are a view of the executable rows. No walk of the graph index.
(defn tuples [n]
  (reduce-kv (fn [m p [op ins outs]]
               (-> m
                   (update :operator conj [p op])
                   (update :input into (map-indexed (fn [i x] [p i x]) ins))
                   (update :output into (map-indexed (fn [i x] [p i x]) outs))))
             {:operator #{} :input #{} :output #{}} (rows n)))

(def analysis
  [{:head [:edge [:x :y]]
    :body [[:input [:p :i :x]] [:output [:p :j :y]]]}
   {:head [:reaches [:x :y]] :body [[:edge [:x :y]]]}
   {:head [:reaches [:x :z]]
    :body [[:edge [:x :y]] [:reaches [:y :z]]]}])

(defn reaches [n] (:reaches (logic/run (tuples n) analysis)))

(defn fresh [size] (vec (repeatedly size ids/new-node-id)))
(defn strongest [n id] (net/network-cell-strongest n id))

(defn check-reflection []
  ;; The query itself is a propagator in the inspected network.
  (let [[x y z u v answer :as cells] (fresh 6)
        [copy-id query-id] (fresh 2)
        rules {copy-id [:copy [x] [y]] query-id [:reachable? [u v] [answer]]}
        parent (facts cells rules)
        child (edit parent copy-id [:copy [x] [z]])]
    (doseq [n [parent child]]
      (let [oracle (reaches n)
            ordinary (expand n)]
        (doseq [a cells b cells]
          (let [expected (contains? oracle [a b])
                ask #(strongest (feed % [(message u a) (message v b)]) answer)]
            (assert (= expected (ask n) (ask ordinary)))))))
    (assert (and (reachable? parent x y) (not (reachable? child x y))
                 (reachable? child x z) (reachable? child u answer)))
    (prn :self-query :ok :ordered-pairs 72)))

(defn check-edits []
  (let [[x y z a b out :as cells] (fresh 6)
        [p q r] (fresh 3)
        rules {p [:add [x x] [a]] q [:sub [a y] [b]] r [:mul [b y] [out]]}
        root (facts cells rules)
        stock (expanded cells rules)
        msgs [(message x 5) (message y 3)]
        [tasks pending] (ce/evaluate-all msgs root)
        changed (edit pending p [:mul [x x] [a]])
        sibling (drain changed tasks)
        plain (drain pending tasks)
        shifted (edit root q [:sub [a z] [b]])
        partial-net (feed shifted msgs)
        complete (feed partial-net [(message z 4)])
        before (reaches root) after (reaches shifted)]
    (assert (and (= (count cells) (count (:env root)) (count (:graph root)))
                 (every? #(not (contains? (:env root) %)) [p q r])))
    (assert (= (:input (tuples root)) #{[p 0 x] [p 1 x] [q 0 a] [q 1 y] [r 0 b] [r 1 y]}))
    (assert (= #{p} (get-in root [:graph x :outputs])))
    (assert (= #{[x a] [x b] [x out] [a b] [a out] [y b] [y out] [b out]} before))
    (assert (= (-> before (disj [y b]) (conj [z b] [z out])) after))
    (assert (= #{r} (get-in shifted [:graph y :outputs])))
    (assert (= #{q} (get-in shifted [:graph z :outputs])))
    (assert (= #{[p :mul] [q :sub] [r :mul]} (:operator (tuples changed))))
    (assert (value/nothing? (strongest partial-net out)))
    (assert (every? #(value/nothing? (strongest root %)) cells))
    (assert (= [21 66 18] (mapv #(strongest % out) [plain sibling complete])))
    (assert (= (:graph stock) (:graph (expand plain))))
    (assert (= (select-keys (:env (feed stock msgs)) cells) (:env plain)))
    (assert (= (select-keys (:env (expand changed)) cells) (:env changed)))
    (assert (= 66 (strongest (drain (expand changed) tasks) out)))
    (assert (= 18 (strongest (feed (expand partial-net) [(message z 4)]) out)))
    (assert (identical? (rows root) (rows plain)))
    (prn :ordered-ports :ok :reachable (count before) :edited (count after)
         :original 21 :queued-edit 66 :rewired 18)))

(defn check-cycle []
  (let [[x y z :as cells] (fresh 3) [p q r] (fresh 3)
        rules {p [:copy [x] [y]] q [:copy [y] [x]] r [:copy [y] [z]]}
        root (facts cells rules) stock (expanded cells rules)]
    (let [expected #{[x x] [x y] [x z] [y y] [y x] [y z]}]
      (assert (= expected (reaches root)))
      (doseq [a cells b cells] (assert (= (contains? expected [a b]) (reachable? root a b)))))
    (doseq [id [x y] v [1 11]]
      (let [msgs [(message id v)] f (feed root msgs)]
        (assert (= [v v v] (mapv #(strongest f %) cells)))
        (assert (= (:env f) (select-keys (:env (feed stock msgs)) cells)))))
    (prn :cyclic-reachability :ok :bidirectional-copy :ok)))

(defn check-small-graphs []
  ;; All directed edge subsets on three cells, excluding direct self-loops.
  ;; Compare potential reachability with actual propagation of a single value.
  (let [cells (fresh 3)
        edges (vec (for [a cells b cells :when (not= a b)] [(ids/new-node-id) [:copy [a] [b]]]))]
    (doseq [mask (range 64)]
      (let [rules (into {} (keep-indexed (fn [i edge] (when (bit-test mask i) edge)) edges))
            n (facts cells rules)
            stock (expanded cells rules)
            paths (reaches n)]
        (doseq [source cells]
          (let [messages [(message source 42)]
                result (feed n messages)]
            (assert (= (:env result) (select-keys (:env (feed stock messages)) cells)))
            (doseq [target cells]
              (let [path? (contains? paths [source target])]
                (assert (= path? (reachable? n source target)))
                (assert (= (or (= source target) path?) (= 42 (strongest result target))))))))))
    (prn :copy-graphs 64 :executions 192 :reachability-checks 576)))

(defn check-ttms []
  (let [[x y z :as cells] (fresh 3) [p q] (fresh 2)
        rules {p [:copy [x] [y]] q [:copy [y] [z]]}
        timeline [[1 :active 10] [2 :active 20] [3 :retracted nil] [4 :active nil] [4 :active 7]]]
    (reduce (fn [[a b] [t status v]]
              (let [premise {:source x :timestamp t :premises-status status}
                    content (support/content (cond-> {:premise-state #{premise}}
                                               v (assoc :base v :support #{premise})))
                    msgs [(message x content)] f (feed a msgs) s (feed b msgs)
                    result (strongest f z)]
                (assert (= (:env f) (select-keys (:env s) cells)))
                (assert (= (or v value/nothing) (datum/layer-value result :base)))
                (assert (= #{premise} (datum/layer-value result :premise-state)))
                (assert (= (if v #{premise} #{}) (datum/support-of result)))
                [f s]))
            [(facts cells rules) (expanded cells rules)] timeline)
    (prn :ttms :ok :observations (mapv last timeline))))

(defn -main [& _]
  (try (check-reflection) (check-edits) (check-cycle) (check-small-graphs) (check-ttms)
       (finally (shutdown-agents))))
