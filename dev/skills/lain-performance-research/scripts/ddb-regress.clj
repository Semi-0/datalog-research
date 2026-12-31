;; Dedicated research JVM. Only freshly prepared, closed integer chains in
;; search/prepare's stock library can contribute context-free rules.
(require '[clojure.java.io :as io] '[clojure.string :as str]
         '[propagators.compiler-2.language.reader :as reader]
         '[search.adapter :as search] '[search.hypotheses :as hypo] '[world.primitives :as world])
(def harness (load-file (str (io/file (.getParentFile (io/file *file*)) "ddb-search-tools.clj"))))
(def path [:machine :ready 0 :state])
(defn small? [x] (and (int? x) (<= -1000000 x 1000000)))
(def arithmetic {'+ + '- - '* *})
(defn operation [form]
  (let [{:keys [name label params closure]} (hypo/candidate form)
        expr (nth closure 2)]
    (when (and (= 3 (count closure)) (= 1 (count params))
               (seq? expr) (= 3 (count expr)) (arithmetic (first expr))
               (not= (first expr) (first params)) (= (first params) (second expr))
               (small? (last expr)))
      {:name name :label (second label) :op (first expr) :k (last expr)})))

(defn chain-spec [forms definitions call target state context]
  (let [ops (mapv operation forms)
        names (vec (distinct (map :name ops)))
        choices (:choices state)
        groups (mapv (group-by :name ops) names)
        input (reduce (fn [expr name]
                        (let [node (get definitions expr expr)]
                          (when (and (seq? node) (= 2 (count node)) (= name (first node)))
                            (second node)))) call (reverse names))]
    (when (and (every? some? ops) (<= 1 (count names) 12)
               (not-any? (conj (set (keys arithmetic)) '=) (concat names (keys definitions)))
               (= names (mapv (get-in state [:test :names]) (map :cell choices)))
               (= (mapv :values choices) (mapv #(mapv :label %) groups))
               (small? input) (small? target))
      {:input input :goal target :groups groups :context context})))

(defn describe [source state]
  (let [[[head arg :as form] & more] (reader/source-forms source)
        body (when (and (= 'ddb:solve head) (= 2 (count form)) (empty? more)
                        (seq? arg) (= 'quote (first arg))) (second arg))]
    (when (and (vector? body) (every? #(and (seq? %) (= 'define (first %))) (butlast body))
               (seq? (last body)) (= 'require (first (last body))))
      (let [expr (second (last body))]
        (when (and (seq? expr) (= 3 (count expr)) (= '= (first expr)))
          (chain-spec (butlast body) {} (second expr) (last expr) state #{}))))))

;; Use the declared endpoint and its live wire evidence. A proof derived
;; from this target expires with the fixed fact that supplied it.
(defn describe-cell [{:keys [goal goal-id fact-id definitions implementations]} state]
  (let [test (:test state)]
    (when (and (:wire test) (= goal-id (:goal test)) fact-id (= 1 (count (:checks test))))
      (let [w (get-in state [:situation :world])
            {:keys [status value evidence]} (world/observe w goal-id)]
        (when (and (= :ready status) (= [fact-id] (mapv :source evidence)))
          (chain-spec implementations definitions goal value state evidence))))))

;; Merge equal reachable states by value and most recent decision. No
;; closure is called here. The host computes bounded arithmetic facts only.
(defn transitions [{:keys [input goal groups]} choices]
  (loop [front [[input {}]] stages (seq (map vector groups choices)) layers () budget 4096]
    (if-let [[group choice] (first stages)]
      (let [n (* (count front) (count group))]
        (when (<= n budget)
          (let [rows (vec (for [[x prev] front {:keys [label op k]} group
                                :let [decision {(:cell choice) label}]]
                            {:from x :to ((arithmetic op) x k) :single decision :pair (merge prev decision)}))]
            (when (every? #(small? (:to %)) rows)
              (recur (distinct (map (juxt :to :single) rows)) (next stages)
                     (conj layers rows) (- budget n))))))
      {:goal goal :layers (vec layers)})))

(defn rules [regress source cur mode]
  (let [state (get-in cur path)]
    (when-let [spec (if-let [m (:model cur)] (describe-cell m state) (describe source state))]
      (when-let [facts (transitions spec (:choices state))]
        (let [{:keys [singles pairs]} (regress facts)
              extra (when (= mode :pairs)
                      (remove (fn [pair] (some #(= % (select-keys pair (keys %))) singles)) pairs))]
          (zipmap (concat singles extra) (repeat (:context spec))))))))

(def chain (slurp (io/resource "examples/hypotheses.lain")))
(defn prepare [lib]
  (search/prepare-query
   (search/open-flow lib (slurp (io/file (.getParentFile (io/file *file*)) "ddb-regress.lain"))) :next))
(defn check [lib regress label src expected]
  (let [cur (search/cursor lib src)
        [gold trace] ((:trace harness) cur nil)
        names (get-in cur (into path [:test :names]))]
    (prn :question label :stock (select-keys gold [:answers :status :tells :recoveries]))
    (assert (= expected (:answers gold)))
    (doseq [mode [:singles :pairs]]
      (let [table (rules regress src cur mode)
            [out actual] ((:trace harness) cur table)]
        (prn mode (select-keys out [:status :tells :recoveries :pruned])
             :rules (mapv #(into (sorted-map) (map (fn [[k v]] [(names k) v])) %) (keys table)))
        (assert (= (select-keys gold [:status :answers]) (select-keys out [:status :answers])))
        (assert (= actual (select-keys trace (keys actual))))
        (doseq [answer expected
                :let [binding (zipmap (:outputs gold) answer)]
                literals (keys table)]
          (assert (not= literals (select-keys binding (keys literals)))))
        (when (= label :mixed) (assert (pos? (:recoveries out))))
        (when (= label :unsat) (assert (zero? (:tells out))))
        (when (= label :opaque) (assert (and (nil? table) (= gold out) (= trace actual))))
        (when (= label :chain) (assert (= 3 (:tells out))))
        (when (= label :paired) (assert (= (if (= mode :pairs) 6 14) (:tells out))))))
    (when (and (#{:chain :paired} label) (not= "verify" (first *command-line-args*))) ((:benchmark harness) #(rules regress src cur %) cur gold))))
(def paired (-> chain (str/replace "minus-four" "minus-thirty-four")
                (str/replace "x 4)" "x 34)") (str/replace "41)" "11)")))
;; Adjacent projections cannot reject the all-one path. Native DDB
;; must still discover contradictions and retain all three valid tuples.
(def mixed
  (str "(ddb:solve '["
       (apply str (for [n '[a b c] k [1 2]]
                    (str "(define " n " ((hypo-net '" n k ") [x] (+ x " k "))) ")))
       "(require (= (c (b (a 5))) 9))])"))
(if (= "library" (first *command-line-args*))
  {:rules rules :prepare prepare :chain chain :mixed mixed :paired paired}
  (try
    (let [lib (search/prepare)
          [regress setup] ((:sample harness) #(prepare lib))
          c (search/cursor lib chain)]
      (prn :setup setup :first-rules (second ((:sample harness) #(rules regress chain c :pairs))))
      (check lib regress :chain chain '[[plus-ten triple minus-four]])
      (check lib regress :paired paired '[[plus-one double minus-one] [plus-ten triple minus-thirty-four]])
      (check lib regress :unsat (str/replace chain "41)" "42)") [])
      (check lib regress :mixed mixed '[[a1 b1 c2] [a1 b2 c1] [a2 b1 c1]])
      (check lib regress :opaque (str/replace chain "(+ x 1)" "(+ (+ x 1) 0)") '[[plus-ten triple minus-four]]))
    (finally (shutdown-agents))))
