;; Dedicated research JVM. Only freshly prepared, closed integer chains in
;; search/prepare's stock library can contribute context-free rules.
(require '[clojure.java.io :as io] '[clojure.string :as str]
         '[propagators.compiler-2.language.reader :as reader]
         '[world.primitives :as world] '[search.adapter :as search] '[search.hypotheses :as hypo])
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

(defn describe [source state]
  (let [[[head arg :as form] & more] (reader/source-forms source)
        body (when (and (= 'ddb:solve head) (= 2 (count form)) (empty? more)
                        (seq? arg) (= 'quote (first arg))) (second arg))]
    (when (and (vector? body) (every? #(and (seq? %) (= 'define (first %))) (butlast body))
               (seq? (last body)) (= 'require (first (last body))))
      (let [ops (mapv operation (butlast body))
            names (vec (distinct (map :name ops)))
            choices (:choices state)
            groups (mapv (group-by :name ops) names)
            expr (second (last body))
            input (reduce (fn [call name]
                            (when (and (seq? call) (= 2 (count call)) (= name (first call)))
                              (second call))) (when (seq? expr) (second expr)) (reverse names))]
        (when (and (every? some? ops) (<= 1 (count names) 12)
                   (not-any? (conj (set (keys arithmetic)) '=) names)
                   (= names (mapv (get-in state [:test :names]) (map :cell choices)))
                   (= (mapv :values choices) (mapv #(mapv :label %) groups))
                   (seq? expr) (= 3 (count expr)) (= '= (first expr))
                   (small? input) (small? (last expr)))
          {:input input :goal (last expr) :groups groups})))))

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
    (when-let [spec (describe source state)]
      (when-let [facts (transitions spec (:choices state))]
        (let [{:keys [singles pairs]} (regress facts)
              extra (when (= mode :pairs)
                      (remove (fn [pair] (some #(= % (select-keys pair (keys %))) singles)) pairs))]
          (zipmap (concat singles extra) (repeat #{})))))))

(defn solve [cur]
  (loop [c cur]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< (get-in c [:machine :steps]) 10000)) (recur (search/step c)))
      (get-in c [:machine :done]))))
(defn run-question [regress source cur mode]
  (let [entries (when mode (rules regress source cur mode))]
    (solve (if (seq entries) (assoc-in cur (into path [:knowledge :entries]) entries) cur))))

(def chain (slurp (io/resource "examples/hypotheses.lain")))
(defn prepare [lib]
  (search/prepare-query
   (search/open-flow lib (slurp (io/file (.getParentFile (io/file *file*)) "ddb-regress.lain"))) :next))
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn sample [f]
  (let [t (.getCurrentThreadCpuTime clock)
        b (.getCurrentThreadAllocatedBytes clock)
        result (f)
        bytes (- (.getCurrentThreadAllocatedBytes clock) b)]
    [result [bytes (- (.getCurrentThreadCpuTime clock) t)]]))
(defn median [rows] (apply mapv (fn [& col] (nth (sort col) (quot (count col) 2))) rows))
(def modes [nil :singles :pairs])
(defn benchmark [regress src cur gold]
  (let [order (if (= "reverse" (first *command-line-args*)) (vec (reverse modes)) modes)
        rounds (mapv (fn [i]
                       (into {} (for [mode (take 3 (drop i (cycle order)))]
                                  [mode (sample #(run-question regress src cur mode))]))) (range 12))]
    (doseq [mode modes]
      (let [xs (map #(get % mode) rounds)]
        (assert (apply = (map first xs)))
        (assert (= (select-keys gold [:answers :status]) (select-keys (ffirst xs) [:answers :status])))
        (prn :mode mode :cost (median (map second (drop 3 xs))))))
    (prn :regression-only (median (repeatedly 9 #(second (sample (fn [] (rules regress src cur :pairs)))))))))

;; Compare ordinary observations, TTMS versions, and reflective port degrees.
;; Dynamically installed neighbor IDs can differ across independent executions.
(defn inspect-port [w port]
  (-> (world/inspect w port)
      (update :node/inputs count)
      (update :node/outputs count)))

(defn trace-children [cur table]
  (loop [c (if (seq table) (assoc-in cur (into path [:knowledge :entries]) table) cur)
         seen {}]
    (if (= :running (get-in c [:machine :status]))
      (let [n (search/step c)
            tip (get-in n path)
            w (get-in tip [:situation :world])
            ports (concat (map :cell (:choices tip)) (mapcat #(cons (:cell %) (:operands %)) (get-in tip [:test :checks])))]
        (recur n (if (and w (> (:tells tip) (get-in c (conj path :tells))))
                   (assoc seen (:assignment tip) (mapv #(inspect-port w %) ports))
                   seen)))
      (let [result (get-in c [:machine :done])]
        (assert (= (:tells result) (count seen)))
        [result seen]))))

(defn check [lib regress label src expected]
  (let [cur (search/cursor lib src)
        [gold trace] (trace-children cur nil)
        names (get-in cur (into path [:test :names]))]
    (prn :question label :stock (select-keys gold [:answers :status :tells :recoveries]))
    (assert (= expected (:answers gold)))
    (doseq [mode [:singles :pairs]]
      (let [table (rules regress src cur mode)
            [out actual] (trace-children cur table)]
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
    (when (and (#{:chain :paired} label) (not= "verify" (first *command-line-args*))) (benchmark regress src cur gold))))
(def paired (-> chain (str/replace "minus-four" "minus-thirty-four")
                (str/replace "x 4)" "x 34)") (str/replace "41)" "11)")))
;; Adjacent projections cannot reject the all-one path. Native DDB
;; must still discover contradictions and retain all three valid tuples.
(def mixed
  (str "(ddb:solve '["
       (apply str (for [n '[a b c] k [1 2]]
                    (str "(define " n " ((hypo-net '" n k ") [x] (+ x " k "))) ")))
       "(require (= (c (b (a 5))) 9))])"))
(try
  (let [lib (search/prepare)
        [regress setup] (sample #(prepare lib))
        c (search/cursor lib chain)]
    (prn :setup setup :first-rules (second (sample #(rules regress chain c :pairs))))
    (check lib regress :chain chain '[[plus-ten triple minus-four]])
    (check lib regress :paired paired '[[plus-one double minus-one] [plus-ten triple minus-thirty-four]])
    (check lib regress :unsat (str/replace chain "41)" "42)") [])
    (check lib regress :mixed mixed '[[a1 b1 c2] [a1 b2 c1] [a2 b1 c1]])
    (check lib regress :opaque (str/replace chain "(+ x 1)" "(+ (+ x 1) 0)") '[[plus-ten triple minus-four]]))
  (finally (shutdown-agents)))
