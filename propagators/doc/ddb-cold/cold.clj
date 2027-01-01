(require '[lab :as lab] '[clojure.string :as str]
 '[bias.probability :as ind] '[bias.priority :as condp1] '[bias.repair :as dir]
 '[propagators.runtime.session.continuation :as cont]
 '[propagators.runtime.ddb.language :as ddb]
 '[propagators.runtime.ddb.facts :as facts]
 '[propagators.compiler.model.env :as env]
 '[propagators.compiler.lowering.application :as app])
(defn numeric [expr n] (str (apply str (for [x ["a" "b" "c"]] (str "(domain " x " (range 1 " n ")) "))) "(define goal " expr ")"))
(defn close-goal [body] (str body " (ddb:solve-all goal) (ddb:close goal)"))
(defn one [id body answers]
  {:id id :parts [[[ 'start (if (seq answers) 'completed 'unsatisfiable) answers] (close-goal body)]]})
(def numbers
  (for [[id n expr pred]
        [['triples 5 "(= (+ (* a a) (* b b)) (* c c))" (fn [a b c] (= (+ (* a a) (* b b)) (* c c)))]
         ['irrelevant 3 "(= b 2)" (fn [_ b _] (= b 2))]
         ['unsat 3 "(> b (* b c))" (constantly false)]
         ['disjunction 3 "(data:pick (= a b) true (= b c))" (fn [a b c] (or (= a b) (= b c)))]
         ['multiple 2 "(data:pick (= a 2) (data:pick (= b 1) (= c 1) false) false)" (fn [a b c] (= [a b c] [2 1 1]))]
         ['consistent 2 "(<= a (* b 2))" (fn [a b _] (<= a (* b 2)))]
         ['slice 3 "(= a 3)" (fn [a _ _] (= a 3))]
         ['transfer 3 "(= b (* b c))" (fn [_ b c] (= b (* b c)))]]
        :let [xs (range 1 (inc n))]]
    (one id (numeric expr n) (vec (for [a xs b xs c xs :when (pred a b c)] [a b c])))))
(def chain (first (str/split (second (first (lab/stages (first lab/cases)))) #"\(define report")))
(def extra
  [(one 'four "(domain x (list 1 2 3 4)) (define goal (= x 4))" [[4]])
   (one 'opaque "(domain x (list 1 2)) (define goal (= ((network [y] (+ y 1)) x) 2))" [[1]])
   (one 'paired (-> chain (str/replace "minus-four" "minus-thirty-four") (str/replace "x 4)" "x 34)") (str/replace "41)" "11)")) '[[plus-one double minus-one] [plus-ten triple minus-thirty-four]])
   (one 'chain-unsat (str/replace chain "41)" "42)") [])
   (one 'chain-opaque (str/replace chain "(+ x 1)" "(+ (+ x 1) 0)") '[[plus-ten triple minus-four]])
   (one 'mixed (str (apply str (for [n '[a b c] k [1 2]]
                    (str "(define " n " ((hypo-net '" n k ") [x] (+ x " k "))) ")))
                 "(define goal (= (c (b (a 5))) 9))") '[[a1 b1 c2] [a1 b2 c1] [a2 b1 c1]])
   (one 'unused "(define a ((hypo-net 'one) [x] (+ x 1))) (define a ((hypo-net 'two) [x] (+ x 2))) (define unused ((hypo-net 'red) [x] x)) (define unused ((hypo-net 'blue) [x] x)) (ddb:open a unused) (define goal (= (a 0) 2))" '[[two red] [two blue]])
   (one 'simple "(domain x (list 1 2)) (domain y (list 1 2)) (define goal (= (+ x y) 3))" [[1 2] [2 1]])
   (one 'missing "(define f ((hypo-net 'late) [x] (+ x unknown))) (define goal (= (f 2) 6))" [])
   (one 'spare "(domain spare (list 1 2)) (domain x (list 1 2)) (define goal (data:pick (= x 2) true false))" [[1 2] [2 2]])])
(def sums
  (for [k [5 6 2 7]]
    (one (symbol (str "sum" k)) (str "(domain x (list 1 2 3)) (domain y (list 1 2 3)) (define goal (data:pick (= (+ x y) " k ") true false))")
         (vec (for [x [1 2 3] y [1 2 3] :when (= (+ x y) k)] [x y])))))
(defn random-order [_ _ _ values seed]
  (ind/rank-values [] {} nil values seed))
(def rankers {:random random-order :individual ind/rank-values :conditional condp1/rank-values :direction dir/rank-values})
(defn solve [s q all? mode seed counters]
  (let [q (assoc q :all? all?)
        run #(ddb/evaluate s q nil)]
    (if (= mode :stock) (run)
      (let [rank (rankers mode)
            propose (facts/base (:program/net s) (env/resolve-binding-id (:program/net s) (:program/env s) 'ddb:propose))
            names (mapv :name (:choices q))
            name-for (zipmap (map :cell (:choices q)) names)
            named (fn [m] (into {} (map (fn [[k v]] [(name-for k) v])) m))
            invoke @#'cont/invoke
            hook (fn [plan [in :as args]]
                   (if-not (identical? propose (:next in)) (invoke plan args)
                     (let [i (dec (count (:stack in)))
                           {:keys [remaining prefix cell]} (peek (:stack in))
                           p (named prefix)
                           n (name-for cell)
                           salt (bit-and 2147483647 (hash [seed p n (count remaining)]))
                           history (when (seq (:tree in))
                                     [{:names names :answers (:answers in)
                                       :nogoods (mapv #(update % :literals named) (:nogoods in))
                                       :tree (mapv (fn [r] {:status (:status r) :path (named (:assignment r))})
                                                   (filter #(= 'conflict (:status %)) (:tree in)))}])
                           order (rank history p n (vec remaining) salt)]
                       (assert (= (frequencies order) (frequencies remaining)))
                       (aset-long counters 0 (inc (aget counters 0)))
                       (when (and (> (count remaining) 1) (or (seq (:nogoods in)) (seq (:answers in))))
                         (aset-long counters 1 (inc (aget counters 1))))
                       (invoke plan [(assoc-in in [:stack i :remaining] order)]))))]
        (with-redefs-fn {#'cont/invoke hook} run)))))
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn bench [s id [stage status gold pending] seed modes]
  (let [q (first (facts/questions s))
        topo #(app/application-topologies (:program/net s))
        before (topo)
        names (mapv :name (:choices q))]
    (assert (and q (nil? (:limit q))))
    (doseq [all? [false true] mode modes]
      (let [cnt (long-array 2)
            start (.getCurrentThreadCpuTime clock) alloc (.getCurrentThreadAllocatedBytes clock)
            out (solve s q all? mode seed cnt)
            cpu (- (.getCurrentThreadCpuTime clock) start) bytes (- (.getCurrentThreadAllocatedBytes clock) alloc)
            {:keys [answers tells recoveries pruned nogoods] :as r} (:report out)]
        (assert (or (= mode :stock) (pos? (aget cnt 0))) [id :hook cnt])
        (assert (if (or all? (empty? gold))
                  (and (= status (:status r)) (= (frequencies gold) (frequencies answers))
                       (= (frequencies pending) (frequencies (lab/paths r 'pending))))
                  (and (= 'satisfied (:status r)) (= 1 (count answers)) (some #{(first answers)} gold)))
                [id stage all? mode status gold pending (select-keys r [:status :answers]) (lab/paths r 'pending)])
        (assert (= answers (lab/paths r 'answer)))
        (when (seq answers) (assert (= (first answers) (mapv second (:premises r)))))
        (doseq [proof nogoods row gold]
          (let [a (zipmap names row)] (assert (not-every? (fn [[k v]] (= (a k) v)) (:literals proof)) [id proof row])))
        (prn [id stage all? mode seed bytes cpu tells recoveries pruned (aget cnt 0) (aget cnt 1)
              (= answers (vec (if all? gold (take 1 gold)))) (hash (:tree r))])
        (flush)))
    (assert (= before (topo)))))
(defn trial [f seed modes]
  (lab/with-session 'upstream
   (fn [session _]
     (doseq [[expected text] (or (:parts f) (lab/stages f))]
       (let [id (:id f)
             expected (if (= id 'missing) '[start pending [] [[late]]] expected)
             entry (atom nil)
             evaluate ddb/evaluate
             data (with-redefs [ddb/evaluate (fn [s q prior] (reset! entry s) (evaluate s q prior))]
                    (lab/submit! session text))]
         (lab/verify-result id expected data)
         (if @entry (bench @entry id expected seed modes)
             (do (assert (= 'waiting (second expected))) (prn [:waiting id]))))))))
(let [[a b group] *command-line-args*
      fixtures (vec (case group "finite" (concat numbers extra sums) "live" lab/cases (concat numbers extra sums lab/cases)))
      arms [:stock :random :individual :conditional :direction]]
  (try
    (doseq [i (range (parse-long a) (parse-long b))
            :let [modes (take 5 (drop (mod i 5) (cycle arms)))]
            f (if (odd? i) (reverse fixtures) fixtures)]
      (trial f i modes))
    (finally (shutdown-agents))))
