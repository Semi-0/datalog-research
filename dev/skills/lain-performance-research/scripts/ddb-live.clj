(require '[search.adapter :as s])
(def cursor (s/cursor (s/prepare) "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))"))
(defn search []
  (loop [c cursor i 0]
    (if (= :running (get-in c [:machine :status]))
      (recur (s/step c) (inc i))
      (do (assert (= 50 i)) (assert (= [[4]] (get-in c [:machine :done :answers]))) c))))
;; Approximate the incremental live heap of a held final cursor.
;; Dedicated HotSpot JVM with synchronous explicit GC required.
(def roots (atom nil))
(defn used []
  (System/gc)
  (Thread/sleep 100)
  (.getUsed (.getHeapMemoryUsage (java.lang.management.ManagementFactory/getMemoryMXBean))))
(try
  (dotimes [_ 10] (search))
  (dotimes [_ 3] (used))
  (doseq [n [8 16]]
    (let [before (used)]
      (reset! roots (vec (repeat n cursor)))
      (let [samples (mapv (fn [i]
                            (swap! roots #(mapv s/step %))
                            (when (= i 50)
                              (doseq [c @roots]
                                (assert (= [[4]] (get-in c [:machine :done :answers])))))
                            (used)) (range 1 51))]
        (reset! roots nil)
        (let [after (used)]
          (prn {:count n :before before :after after
                :added-per-cursor (mapv #(quot (- % before) n) samples)
                :released-per-cursor (quot (- (peek samples) after) n)})))))
  (finally (shutdown-agents)))
