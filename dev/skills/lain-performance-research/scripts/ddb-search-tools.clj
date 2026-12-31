;; Common harness for the two finite regression probes. Load in a fresh JVM.
(require '[world.primitives :as world] '[search.adapter :as search])
(def cursor-path [:machine :ready 0 :state])
(defn solve [cur]
  (loop [c cur]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< (get-in c [:machine :steps]) 10000)) (recur (search/step c)))
      (get-in c [:machine :done]))))
(defn run-question [make-table cur mode]
  (let [entries (when mode (make-table mode))]
    (solve (if (seq entries) (assoc-in cur (into cursor-path [:knowledge :entries]) entries) cur))))

(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn sample [f]
  (let [t (.getCurrentThreadCpuTime clock)
        b (.getCurrentThreadAllocatedBytes clock)
        result (f)
        bytes (- (.getCurrentThreadAllocatedBytes clock) b)]
    [result [bytes (- (.getCurrentThreadCpuTime clock) t)]]))
(defn median [rows] (apply mapv (fn [& col] (nth (sort col) (quot (count col) 2))) rows))
(def modes [nil :singles :pairs])
(defn benchmark [make-table cur gold]
  (let [order (if (= "reverse" (first *command-line-args*)) (vec (reverse modes)) modes)
        rounds (mapv (fn [i]
                       (into {} (for [mode (take 3 (drop i (cycle order)))]
                                  [mode (sample #(run-question make-table cur mode))]))) (range 12))]
    (doseq [mode modes]
      (let [xs (map #(get % mode) rounds)]
        (assert (apply = (map first xs)))
        (assert (= (select-keys gold [:answers :status]) (select-keys (ffirst xs) [:answers :status])))
        (prn :mode mode :cost (median (map second (drop 3 xs))))))
    (prn :regression-only (median (repeatedly 9 #(second (sample (fn [] (make-table :pairs)))))))))

;; Compare ordinary observations, TTMS versions, and reflective port degrees.
;; Dynamically installed neighbor IDs can differ across independent executions.
(defn inspect-port [w port]
  (-> (world/inspect w port)
      (update :node/inputs count)
      (update :node/outputs count)))

(defn trace-children [cur table]
  (loop [c (if (seq table) (assoc-in cur (into cursor-path [:knowledge :entries]) table) cur)
         seen {}]
    (if (= :running (get-in c [:machine :status]))
      (let [n (search/step c)
            tip (get-in n cursor-path)
            w (get-in tip [:situation :world])
            ports (concat [(get-in tip [:test :goal])] (map :cell (:choices tip)) (mapcat #(cons (:cell %) (:operands %)) (get-in tip [:test :checks])))]
        (recur n (if (and w (> (:tells tip) (get-in c (conj cursor-path :tells))))
                   (assoc seen (:assignment tip) (mapv #(inspect-port w %) ports))
                   seen)))
      (let [result (get-in c [:machine :done])]
        (assert (= (:tells result) (count seen)))
        [result seen]))))

{:solve solve :benchmark benchmark :trace trace-children :sample sample}
