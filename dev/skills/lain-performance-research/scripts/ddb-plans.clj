(require '[search.adapter :as s] '[propagators.cells.cell :as cell] '[propagators.network :as n]
         '[propagators.propagator :as p] '[propagators.compiler-2.runtime.declaration-effects :as ef])
(def source "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))")
(def cursor (s/cursor (s/prepare) source))
(def ^com.sun.management.ThreadMXBean mx (java.lang.management.ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes mx))
(defn solve []
  (loop [c cursor i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i 50)) (recur (s/step c) (inc i)))
      (do (assert (= 50 i)) (assert (= [[4]] (get-in c [:machine :done :answers]))) (:machine c)))))
(def gold (solve))
(def aliases
  (reduce (fn [m e]
            (if (and (cell/cell? e) (symbol? (cell/cell-name e)))
              (let [f (cell/cell-strongest e)]
                (if (and (map? f) (:gur.flat/name f))
                  (update m (:gur.flat/name f) (fnil conj (sorted-set)) (cell/cell-name e)) m)) m))
          {} (vals (n/net-env (:network cursor)))))
(defn trial []
  (let [plans (java.util.IdentityHashMap.) labels (volatile! {}) costs (volatile! [])
        a @#'s/application v @#'s/invoke
        old (long-array 1)
        record (fn [idx phase f x y]
                 (let [before (aget old 0) t (alloc) r (f x y) amount (- (alloc) t)
                       sub (- (aget old 0) before)]
                   (aset old 0 (+ before amount))
                   (vswap! costs conj [idx phase (- amount sub)]) r))]
    (with-redefs [s/application (fn [n f]
                                  (let [idx (inc (count @labels)) plan (record idx :prepare a n f)]
                                    (.put plans plan idx)
                                    (vswap! labels assoc idx (get aliases (:gur.flat/name f))) plan))
                  s/invoke (fn [x arg] (record (.get plans x) :invoke v x arg))]
      (let [t (alloc) result (solve) amount (- (alloc) t)]
        (assert (= gold result))
        [amount (mapv (fn [[idx rows]]
                        (let [b (group-by second rows)]
                          [idx (get @labels idx) (count (:invoke b))
                           (reduce + (map last (:prepare b))) (reduce + (map last (:invoke b)))]))
                      (sort-by key (group-by first @costs)))]))))
(dotimes [_ 6] (trial))
(def samples (vec (repeatedly 7 trial)))
(assert (apply = (map #(mapv (fn [r] (subvec r 0 3)) (second %)) samples)))
(let [[amount rows] (nth (sort-by first samples) 3)]
  (prn :total amount :prepare (reduce + (map #(nth % 3) rows)) :invoke (reduce + (map last rows)))
  (doseq [r rows] (prn r)))
(shutdown-agents)
