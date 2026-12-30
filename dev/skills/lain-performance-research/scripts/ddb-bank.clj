(require '[search.adapter :as s] '[propagators.cells.cell :as cell] '[propagators.network :as n])
(def cursor (s/cursor (s/prepare) "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))"))
(def ^com.sun.management.ThreadMXBean mx (java.lang.management.ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes mx))
(defn solve [start]
  (loop [c start i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i 50)) (recur (s/step c) (inc i)))
      (do (assert (= 50 i)) (assert (nil? (::s/plans c))) (assert (= [[4]] (get-in c [:machine :done :answers]))) (:machine c)))))
(def root (:network cursor))
(def plans (volatile! {}))
(def orig @#'s/application)
(def gold (with-redefs [s/application (fn [n f]
                                        (assert (identical? root n))
                                        (let [p (orig n f)] (vswap! plans assoc f p) p))]
            (solve cursor)))
(def classifier (some #(when (and (cell/cell? %) (= 'classify (cell/cell-name %))) (cell/cell-strongest %)) (vals (n/net-env root))))
(assert (= 14 (count @plans)))
(assert (contains? @plans classifier))
