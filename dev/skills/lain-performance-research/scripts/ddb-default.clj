;; Isolated research entry point. The World and AMB libraries stay unchanged.
(require '[clojure.java.io :as io] '[clojure.string :as str]
         '[benchmarks.cases :as cases] '[benchmarks.first-answer :as first-answer]
         '[search.adapter :as search] '[search.stream :as stream]
         '[world.primitives :as world] '[propagators.compiler-2.session :as session]
         '[examples.lain.amb.repair-enumeration :as repair]
         '[examples.lain.amb.learning-checkpoint-benchmark :as bench]
         '[examples.lain.amb.solver-lain :as solver])

(defn sibling [file] (io/file (.getParentFile (io/file *file*)) file))
(defn component [file]
  (binding [*command-line-args* ["library"]]
    (load-file (str (sibling file)))))
(def numerical (component "ddb-numeric.clj"))
(def hypotheses (component "ddb-regress.clj"))
(def tools (:tools numerical))
(def ready [:machine :ready 0 :state])

(defn prepare-default []
  (let [lib (world/source (search/prepare) "upstream" (slurp (sibling "ddb-upstream.lain")))]
    {:lib lib :selector (session/binding-value lib 'upstream:choose)
     :numeric (delay ((:prepare numerical) lib))
     :hypo (delay ((:prepare hypotheses) lib))}))

(defn table [{:keys [lib numeric hypo]} src cur]
  (let [s (get-in cur ready)]
    (when (and (empty? (get-in s [:knowledge :entries]))
               (not (contains? (:test s) :max-branches)))
      (if (get-in s [:test :checks])
        ((:rules hypotheses) @hypo src cur :pairs)
        (:entries ((:derive numerical) lib @numeric cur :pairs))))))

;; At the last participating choice the entire literal set is available.
;; Preserve the current root and versioned context of every imported proof.
(defn place [cur selector entries]
  (let [s (get-in cur ready)
        order (zipmap (map :cell (:choices s)) (range))
        empty-port (assoc (:knowledge s) :entries {})
        ports (reduce-kv (fn [m literals context]
                           (assoc-in m [(apply max-key order (keys literals)) :entries literals] context))
                         (zipmap (keys order) (repeat empty-port)) entries)]
    (assoc-in cur ready (-> s (assoc :ports ports)
                            (update :choices #(mapv (fn [x] (assoc x :choose selector)) %))))))

(defn route
  ([env src cur] (route env src cur :upstream))
  ([env src cur arm]
   (let [rows (when-not (= arm :world) (table env src cur))]
     (cond
       (empty? rows) cur
       (= arm :shared) (assoc-in cur (into ready [:knowledge :entries]) rows)
       (= arm :upstream) (place cur (:selector env) rows)
       :else (throw (ex-info "Unknown arm" {:arm arm}))))))

(defn questions []
  (let [{:keys [chain mixed paired]} hypotheses
        wire (slurp (io/resource "examples/solve-cell.lain"))]
    (concat
     [[:four (:four numerical) [[4]]]
      [:first (cases/source (first cases/cases)) [[3 4 5]]]]
     (for [f cases/cases] [(:case f) (cases/source f) (cases/oracle f) f])
     [[:cell wire '[[plus-ten triple minus-four]]]
      [:cell-reverse (str/replace wire "(<-> result 41)" "(<-> 44 result)") '[[plus-ten triple minus-one]]]
      [:cell-unsat (str/replace wire "41)" "42)") []]
      [:cell-paired (-> wire (str/replace "minus-four" "minus-thirty-four")
                        (str/replace "x 4)" "x 34)") (str/replace "41)" "11)"))
       '[[plus-one double minus-one] [plus-ten triple minus-thirty-four]]]
      [:cell-opaque (str/replace wire "(+ x 1)" "(+ (+ x 1) 0)") '[[plus-ten triple minus-four]]]
      [:cell-stages (-> wire (str/replace "(define result" "(define initial (a 5)) (define middle (b initial)) (define result")
                        (str/replace "(c (b (a 5)))" "(c middle)"))
       '[[plus-ten triple minus-four]]]
      [:chain chain '[[plus-ten triple minus-four]]]
      [:paired paired '[[plus-one double minus-one] [plus-ten triple minus-thirty-four]]]
      [:mixed mixed '[[a1 b1 c2] [a1 b2 c1] [a2 b1 c1]]]
      [:chain-unsat (str/replace chain "41)" "42)") []]
      [:skip "(ddb:solve '[(define a ((hypo-net 'one) [x] (+ x 1))) (define a ((hypo-net 'two) [x] (+ x 2))) (define unused ((hypo-net 'red) [x] x)) (define unused ((hypo-net 'blue) [x] x)) (require (= (a 0) 2))])" '[[two red] [two blue]]]
      [:opaque (:opaque numerical) [[1]]]
      [:chain-opaque (str/replace chain "(+ x 1)" "(+ (+ x 1) 0)") '[[plus-ten triple minus-four]]]])))

(defn amb-control [fixture]
  (let [compiled (solver/compile-source (bench/program (:expr fixture) (cases/domain fixture)))
        q (bench/question-of (:network (solver/prepare compiled)))
        built (repair/extend-question q)]
    {:check #(bench/sound-nogoods? q (:logical-nogoods %) (cases/oracle fixture))
     :run #(repair/run built)}))

(defn median-cost [samples]
  (apply mapv (fn [& col] (nth (sort col) (quot (count col) 2))) samples))

;; The existing first-witness adapter selects its own solver, disables the
;; answer blocker, and returns one witness. Include its selection overhead.
(defn first-control []
  (let [fixture (first cases/cases)
        arm (first-answer/stock fixture)
        turns (vec (repeatedly 12
                               (fn []
                                 (let [[out cost] ((:sample tools) (:run arm))
                                       result (:result out)]
                                   (first-answer/check fixture arm result)
                                   [(:answers result) cost]))))]
    (assert (apply = (map first turns)))
    (prn {:fixture :first :amb-answer (ffirst turns)
          :cost {:amb (median-cost (map second (drop 3 turns)))}})))

(defn verify-coverage [state facts answers]
  (let [assignments (reduce (fn [xs {:keys [cell values]}]
                              (for [m xs v values] (assoc m cell v)))
                            [{}] (:choices state))
        accepted (set answers)]
    (doseq [m assignments]
      (let [tuple (mapv m (:outputs state))
            blocked (some #(= % (select-keys m (keys %))) (keys facts))]
        (assert (= (not (contains? accepted tuple)) (boolean blocked)) tuple)))))

(defn compare-question [env [label src expected fixture] trials reverse?]
  (let [cur (cond-> (search/cursor (:lib env) src)
              (= label :first) (assoc-in (into ready [:test :first-answer]) true))
        oracle (if (= label :first) (cases/oracle (first cases/cases)) expected)
        rows (table env src cur)
        [baseline before] ((:trace tools) cur nil)
        [previous shared] ((:trace tools) (route env src cur :shared) nil)
        [candidate after] ((:trace tools) (route env src cur) nil)
        results {:world baseline :shared previous :upstream candidate}
        amb (when fixture (amb-control fixture))
        arms (cond-> [:world :shared :upstream] amb (conj :amb))
        order (if reverse? (vec (reverse arms)) arms)
        run (fn [arm] (if (= arm :amb) ((:run amb))
                          ((:solve tools) (route env src cur arm))))]
    (assert (= expected (:answers baseline) (:answers previous) (:answers candidate)) label)
    (assert (= (:status baseline) (:status previous) (:status candidate)))
    (assert (= after shared (select-keys before (keys after))))
    (assert (cases/sound? (assoc baseline :knowledge rows) oracle))
    (assert (every? #(cases/sound? % oracle) (vals results)))
    (when-not (= label :first)
      (verify-coverage (get-in cur ready) (merge rows (:knowledge candidate)) oracle))
    (when (#{:opaque :chain-opaque :cell-opaque :skip} label)
      (assert (and (nil? rows) (= baseline previous candidate))))
    (when (#{:cell :cell-reverse :cell-unsat :cell-stages :cell-paired} label)
      (let [s (get-in cur ready)
            target (world/observe (get-in s [:situation :world]) (get-in s [:test :goal]))]
        (assert (and (get-in s [:test :wire]) (seq rows) (seq (:evidence target))
                     (every? #{(:evidence target)} (vals rows))
                     (= (case label :cell-unsat 0 :cell-paired 6 3) (:tells candidate))
                     (zero? (:recoveries candidate))) label)))
    (when (#{:four :first :chain :pythagorean :paired} label) (assert (seq rows) label))
    (let [warm (if (zero? trials) 0 3)
          turns (for [r (range (+ warm (max 1 trials)))]
                  (into {} (for [arm (take (count arms) (drop r (cycle order)))]
                             (let [[out cost] ((:sample tools) #(run arm))]
                               (if (= arm :amb)
                                 (assert (and (= :completed (:status out)) (= expected (:answers out)) ((:check amb) out)))
                                 (assert (= out (results arm)) [label arm]))
                               [arm cost]))))
          measured (drop warm (vec turns))]
      (prn {:fixture label :answers (count expected) :static (count rows)
            :tells (mapv #(get-in results [% :tells]) [:world :shared :upstream])
            :learned (count (:knowledge candidate))
            :cost (when (pos? trials)
                    (into {} (for [a arms] [a (median-cost (map a measured))])))})
      (flush))))

(def resume (component "ddb-resume.clj"))

(defn live [env input]
  (stream/run (:lib env) input (resume (:lib env) #(route env nil %) (:solve tools) :reuse)))

(defn verify-open [env]
  (let [source (slurp (io/resource "examples/open.lain"))
        run (fn [text]
              (with-open [r (io/reader (java.io.StringReader. text))]
                (binding [*out* (java.io.StringWriter.)] (live env r))))
        witness (run source)
        all (run (str (-> source (str/replace "ddb:solve" "ddb:solve-all")
                          (str/replace "(console:out result)" ""))
                      "\n(ddb:close result)"))]
    (assert (= '[:satisfied [[plus-ten triple minus-three]] 3]
               ((juxt :status :answers :tells) witness)))
    (assert (= (select-keys witness [:answers :tells]) (select-keys all [:answers :tells])))
    (assert (= :completed (:status all)))))

(try
  (let [[mode n only] *command-line-args*
        env (prepare-default)]
    (cond
      (= mode "local") ((load-file (str (sibling "ddb-local.clj"))) env (rest *command-line-args*))
      (= mode "incremental") ((load-file (str (sibling "ddb-incremental.clj"))) env route tools (rest *command-line-args*))
      (= mode "-") (live env (io/reader *in*))
      (= mode "first-control") (first-control)
      (#{"verify" "normal" "reverse"} mode)
      (let [qs (filter #(or (nil? only) (= only (name (first %)))) (questions))
            trials (if (= mode "verify") 0 (parse-long (or n "9")))]
        (assert (and (seq qs) (or (= mode "verify") (pos-int? trials))))
        (doseq [q qs] (compare-question env q trials (= mode "reverse")))
        (when (and (= mode "verify") (nil? only)) (verify-open env)))
      :else
      (let [src (if mode (slurp mode) (cases/source (first cases/cases)))]
        (if (stream/live-source? src)
          (with-open [input (io/reader (java.io.StringReader. src))] (live env input))
          (let [cur (search/cursor (:lib env) src)
                routed (route env src cur)
                out ((:solve tools) routed)]
            (prn (assoc (select-keys out [:status :answers :tells :recoveries :pruned])
                        :strategy (if (identical? cur routed) :world :upstream))))))))
  (finally (shutdown-agents)))
