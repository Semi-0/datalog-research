;; One live question, solved after each incoming form, through first witness.
(require '[clojure.string :as str] '[world.program :as program]
         '[search.proof :as proof] '[search.adapter :as search] '[search.stream :as stream]
         '[clojure.java.io :as io] '[propagators.compiler-2.session :as session]
         '[world.primitives :as world] '[world.situations :as sit])
(declare sibling local-run local-lib adaptive-lib tools live prepare-default route)

(defn local-cases []
  (let [sum (slurp (sibling "local-sum.lain"))
        chain (slurp (sibling "local-chain.lain"))
        opaque (str/replace chain "(* x 2)" "(+ (* x 2) 0)")]
    (array-map :sum [sum [[3 7]]] :chain [chain '[[plus-ten triple minus-four]]]
               :opaque [opaque '[[plus-ten triple minus-four]]]
               :partial [(slurp (sibling "local-partial.lain")) '[[one identity ten minus-one]]])))

(defn observation [out]
  [(mapv (juxt :status :answers) (:trace out)) (:console out)])

(defn totals [out]
  (mapv #(reduce + (map % (:trace out))) [:tells :recoveries :pruned]))

;; Inspect proofs before DDB consumes them. A rejected pivot must have
;; current external support and cannot cover any benchmark witness.
(defn inspect-local [env text expected k arm]
  (let [declaration #(get (session/binding-value (:lib env) %) :compiler-2/declaration-id)
        reuse (declaration 'reuse-nogood)
        learned (declaration 'learn-nogood)
        active (declaration 'local:choose)
        gate (declaration 'adaptive:gate)
        offset (declaration 'adaptive:offset)
        counters (volatile! {})
        events (volatile! [])
        pending (volatile! nil)
        inspect
        (fn [id s]
          (let [w (get-in s [:situation :world])]
            (when (or (= id gate) (= id offset) (= id active))
              (let [frame (peek (:stack s))
                    pivot (:source frame)
                    proposal (assoc (:prefix frame) pivot (first (:remaining frame)))
                    port (get-in s [:ports pivot])
                    static (and port (proof/match port (:situation s) proposal))
                    count! #(vswap! counters update % (fnil inc 0))]
                (if (= id gate)
                  (count! (if static :covered :uncovered))
                  (do
                    (count! :inverse)
                    (when (= arm :adaptive) (assert (nil? static)))))
                (when (= id offset)
                  (let [stage (world/observe w (get-in s [:inverse :input]))
                        goal (world/observe w (get-in s [:test :goal]))]
                    (doseq [o [stage goal]]
                      (assert (= :ready (:status o)))
                      (assert (seq (:evidence o)))
                      (assert (world/current-evidence? (world/network w) (:evidence o)))
                      (assert (seq (:node/inputs (world/inspect w (:cell o))))))
                    (vreset! pending (- (:value goal) (:value stage)))))))
            (when (= id active)
              (let [o (world/observe w (get-in s [:inverse :port]))]
                (assert (= :ready (:status o)))
                (assert (seq (:evidence o)))
                (assert (world/current-evidence? (world/network w) (:evidence o)))
                (assert (seq (:node/inputs (world/inspect w (:cell o)))))
                (vreset! pending (:value o))))
            (when (or (= id reuse) (= id learned))
              (let [{:keys [literals context root-id]} (:proof s)
                    sources (:outputs s)
                    witness (zipmap sources (first expected))]
                (assert (= root-id (sit/root-id (:situation s))))
                (assert (world/current-evidence? (world/network w) context))
                ;; Only a pivot failure can survive a growing domain.
                ;; An exhaustion proof can be valid on an earlier revision.
                (when (and (= id reuse) (= (count sources) (count literals)))
                  (let [tuple (mapv literals sources)]
                    (assert (seq context))
                    (assert (not= literals witness))
                    (vswap! events conj [tuple @pending])))))))
        out (binding [search/*event* inspect] (local-run env arm (program/forms text)))]
    (assert (= expected (-> out :trace peek :answers)))
    (when-not (= k :partial)
      (assert (= (case k :sum 4 :chain 0 :opaque 7) (count @events))))
    (when (= arm :adaptive)
      (case k
        :chain (assert (empty? @counters))
        :partial (do
                   (assert (pos? (get @counters :covered 0)))
                   (assert (= (:inverse @counters) (:uncovered @counters)))
                   (assert (= '[[[one identity one minus-one] 8]] @events)))
        (assert (pos? (:inverse @counters)))))
    (when (= k :sum)
      (doseq [[[x y] need] @events]
        (assert (and (= need (- 10 x)) (not= y need)))))
    (prn :rejected k arm @counters @events)
    out))

(defn stock-output [text]
  (let [stream-text (-> text
                        (str/replace #"(?m)^\(choose [abcd]\)\n" "")
                        (str/replace #"\(<-> result (41|15)\)" "$0\n(ddb:solve result)"))]
    (with-open [r (io/reader (java.io.StringReader. stream-text))]
      (with-out-str (live (prepare-default) r)))))

(defn local-controls [env]
  (let [console env
        candidate (adaptive-lib (local-lib console))
        fresh #(local-run console :fresh (program/forms %))
        local #(local-run candidate :adaptive (program/forms %))
        cases (local-cases)
        sum (first (:sum cases))
        chain (first (:chain cases))]
    (doseq [[k [text answer]] cases]
      (let [out (inspect-local candidate text answer k :adaptive)
            eager (inspect-local candidate text answer k :local)]
        (assert (= (observation out) (observation eager)))
        (assert (= (observation out) (observation (fresh text))))
        (when (not= :sum k)
          (assert (= (stock-output text)
                     (with-out-str (run! prn (first (:console out))) (prn {:status :satisfied})))))))
    (doseq [[label text answer]
            [[:no-witness (str/replace sum "(domain y (list 7))" "") []]
             [:reverse (str/replace sum "(choose x)\n(choose y)" "(choose y)\n(choose x)") [[7 3]]]
             [:early-input "(choose x) (choose y) (constraint:+ x y 1)
                            (console:out result) (domain y (list 0 -2))
                            (domain x (list -1 3))" [[3 -2]]]
             [:late-chain (str/replace chain "result 41" "result 42") []]
             [:late-opaque (str (str/replace chain "result 41" "result 42")
                                " (define b ((hypo-net 'late) [x] (+ (* x 3) 1)))")
              '[[plus-ten late minus-four]]]
             [:unknown-final (str/replace chain "(- x 4)" "(+ (- x 4) 0)") '[[plus-ten triple minus-four]]]]]
      (let [control (fresh text) actual (local text)]
        (assert (= (observation control) (observation actual)) label)
        (assert (= answer (-> actual :trace peek :answers)) label)
        (assert (= (if (seq answer) :satisfied :open) (-> actual :trace peek :status)))
        (when-not (seq answer) (assert (empty? (:console actual))))
        (prn :checked label answer)))
    (doseq [text ["(choose x) (choose y) (constraint:+ x y 1) (domain z (list 3))"
                  "(choose x) (choose y) (constraint:+ x y 1) (domain x (list 3 3))"
                  "(choose x) (choose y) (constraint:+ x y 1) (domain x (list false))"]]
      (assert (try (local text) false (catch clojure.lang.ExceptionInfo _ true))))
    (prn :controls :passed)))

(defn finite-replay [env]
  ;; The stock numeric API has no offer stream. Rebuild only when both
  ;; domains are populated. Do not charge a new JVM or library per update.
  (mapv (fn [ys]
          (let [source (str "(domain x (list 3 5)) (domain y (list " ys "))"
                            " (choose x) (choose y) (define result (+ x y))"
                            " (<-> result 10) (ddb:solve result)")
                cur (search/cursor (:lib env) source)
                out ((:solve tools) (route env source cur))]
            (select-keys out [:status :answers :tells :recoveries])))
        ["4" "4 6" "4 6 7"]))

(defn replay-check [order n]
  (let [env (prepare-default)
        local (local-lib (update env :lib stream/console))
        sum (first (:sum (local-cases)))
        runs {:finite #(finite-replay env)
              :live #(local-run local :local (program/forms sum))}
        arms (if (= order "reverse") [:live :finite] [:finite :live])
        gold (into {} (for [arm arms] [arm ((runs arm))]))]
    (assert (= [[] [] [[3 7]]] (mapv :answers (:finite gold))
               (mapv :answers (take-last 3 (:trace (:live gold))))))
    (prn :replay (:finite gold))
    (doseq [i (range -2 n) arm (if (even? i) arms (reverse arms))]
      (let [start (System/nanoTime)
            [answer [b cpu]] ((:sample tools) (runs arm))
            wall (- (System/nanoTime) start)]
        (assert (= (gold arm) answer))
        (when (>= i 0) (println "sample sum" i (name arm) b cpu wall) (flush))))))

(defn local-check [env [order n only]]
  (let [arms (if (= order "reverse") [:adaptive :local :base] [:base :local :adaptive])
        local (local-lib env)
        envs {:base env :fresh env :local local :adaptive (adaptive-lib local)}
        trials (parse-long (or n "0"))]
    (doseq [[k [text answer]] (local-cases) :when (or (not only) (= only (name k)))]
      (let [run #(local-run (envs %) % (program/forms text))
            control (into {} (for [arm (conj arms :fresh)] [arm (run arm)]))]
        (assert (apply = (map observation (vals control))) [k control])
        (assert (= answer (-> control :base :trace peek :answers)) k)
        (prn :verified k (-> control :base :console)
             (into {} (for [[arm out] control] [arm (totals out)])))
        (flush)
        (when (pos? trials)
          (doseq [i (range -2 trials)
                  arm (take 3 (drop (mod i 3) (cycle arms)))]
            (let [start (System/nanoTime)
                  [out [b cpu]] ((:sample tools) #(run arm))
                  wall (- (System/nanoTime) start)]
              (assert (= out (control arm)))
              (when (>= i 0) (println "sample" (name k) i (name arm) b cpu wall) (flush)))))))))
local-check
