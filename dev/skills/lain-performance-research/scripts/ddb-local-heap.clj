;; One dedicated JVM per workload. The heap deltas include the actual
;; paused stack roots of local-run, but never include native stack bytes.
(require '[search.model :as model] '[world.program :as program])
(import '[java.lang.management ManagementFactory]
        '[java.util.concurrent CountDownLatch TimeUnit])
(declare sibling local-lib adaptive-lib local-run)
(def heap-bean (ManagementFactory/getMemoryMXBean))
(defn live-bytes []
  (System/gc)
  (Thread/sleep 25)
  (.getUsed (.getHeapMemoryUsage heap-bean)))

(defn checkpoint-bytes []
  (let [readings (take-last 3 (repeatedly 7 live-bytes))]
    (second (sort readings))))

(defn pause-point [n] [(CountDownLatch. n) (promise)])
(defn pause-worker [[^CountDownLatch barrier resume]]
  (.countDown barrier)
  @resume)

(defn retained-batch [env text expected n]
  (let [[start waiting published complete :as stages] (vec (repeatedly 4 #(pause-point n)))
        sessions (atom [])
        summaries (atom [])
        errors (atom [])
        publish model/publish
        collect (fn [m cur out]
                  (let [turn (publish m cur out)]
                    (when (= :satisfied (:status out))
                      (assert (= expected (:answers out)))
                      (assert (:session turn))
                      (swap! sessions conj (:session turn))
                      (pause-worker published))
                    turn))
        run (fn []
              (try
                (pause-worker start)
                (let [forms (vec (program/forms text))
                      late (lazy-seq (pause-worker waiting) [(peek forms)])
                      out (local-run env :adaptive (concat (pop forms) late))]
                  (assert (= expected (-> out :trace peek :answers)))
                  (assert (seq (:console out)))
                  (swap! summaries conj out))
                (pause-worker complete)
                (catch Throwable t
                  (swap! errors conj t)
                  (doseq [[^CountDownLatch latch _] stages] (.countDown latch)))))
        threads (vec (repeatedly n #(Thread. ^Runnable run)))
        sample (fn [[^CountDownLatch barrier _]]
                 (when-not (.await barrier 180 TimeUnit/SECONDS) (throw (ex-info "Barrier timeout" {})))
                 (when-let [t (first @errors)] (throw t))
                 (checkpoint-bytes))]
    (with-redefs [model/publish collect]
      (try
        (run! #(.start ^Thread %) threads)
        (let [before (sample start)
              _ (deliver (second start) true)
              idle (sample waiting)
              _ (deliver (second waiting) true)
              active (sample published)
              _ (deliver (second published) true)
              _ (deliver (second complete) true)
              _ (run! #(.join ^Thread %) threads)
              held (sample complete)
              _ (assert (= n (count @sessions) (count @summaries)))
              _ (reset! sessions [])
              output (checkpoint-bytes)
              _ (reset! summaries [])
              after (checkpoint-bytes)
              delta #(quot (- % before) n)]
          {:n n :before before :waiting (delta idle) :publishing (delta active)
           :held-with-output (delta held) :session-only (quot (- held output) n)
           :output-only (quot (- output after) n) :drift (delta after) :after after})
        (finally
          (doseq [[_ release] stages] (deliver release true))
          (run! #(.join ^Thread %) threads))))))

(defn heap-main [env [which & sizes]]
  (let [collector (mapv #(.getName %) (ManagementFactory/getGarbageCollectorMXBeans))
        _ (assert (some #{"MarkSweepCompact"} collector) "Use -XX:+UseSerialGC")
        expected (case which "sum" [[3 7]] "chain" '[[plus-ten triple minus-four]])
        text (slurp (sibling (str "local-" which ".lain")))
        lib (adaptive-lib (local-lib env))]
    ;; Resolve the delayed Lain resource while the launcher file is bound.
    (force (:hypo env))
    (prn :collector collector :case which)
    (dotimes [_ 1] (retained-batch lib text expected 2))
    (doseq [size (or (seq sizes) ["8" "16"])]
      (let [n (parse-long size)]
        (assert (<= 1 n 32))
        (prn :heap which (retained-batch lib text expected n))
        (flush)))))
heap-main
