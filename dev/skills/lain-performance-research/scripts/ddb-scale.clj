(require '[search.adapter :as s] '[clojure.string :as str] '[propagators.propagator :as p])
(def library (s/prepare))
(def ^com.sun.management.ThreadMXBean mx (java.lang.management.ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes mx))
(defn solve [cursor width]
  (loop [c cursor i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i (* 100 width))) (recur (s/step c) (inc i)))
      (do (assert (= [[width]] (get-in c [:machine :done :answers]))) [i (:machine c)]))))
(defn collect [cursor width install?]
  (let [a @#'s/application v @#'s/invoke make p/construct-propagator costs (long-array 9)
        phase (long-array 1)
        wrap (fn [idx f]
               (fn [x y]
                 (let [parent (aget phase 0)
                       _ (aset phase 0 (long idx))
                       t (alloc) r (f x y) d (- (alloc) t)]
                   (aset phase 0 parent)
                   (aset costs idx (+ (aget costs idx) d))
                   (aset costs parent (- (aget costs parent) d))
                   (aset costs (+ 3 idx) (inc (aget costs (+ 3 idx))))
                   r)))
        hook (fn [& args]
               (let [f (apply make args)]
                 (if (= 5 (count args))
                   (fn [g] (let [i (+ 6 (aget phase 0))] (aset costs i (inc (aget costs i))) (f g))) f)))]
    (with-redefs [s/application (wrap 1 a) s/invoke (wrap 2 v) p/construct-propagator (if install? hook make)]
      (let [t (alloc) result (solve cursor width) d (- (alloc) t)]
        (aset costs 0 (+ (aget costs 0) d))
        [d (vec costs) result]))))
(try
  (doseq [width [4 1 2 4 8 16]]
    (let [source (str "(let-cell [x] (domain x (list " (str/join " " (range 1 (inc width))) ")) (require (= x " width ")) (solve ddb x))")
          cursor (s/cursor library source) ref (solve cursor width)
          trial (fn [flag] (let [r (collect cursor width flag)] (assert (= ref (last r))) r))]
      (dotimes [_ 4] (trial false))
      (let [[d costs] (nth (sort-by first (repeatedly 7 #(trial false))) 3)
            [a b] (repeatedly 2 #(trial true))]
        (assert (= (subvec (second a) 4) (subvec (second b) 4)))
        (prn :width width :steps (first ref) :bytes d :preparation (costs 1) :invocation (costs 2)
             :calls (subvec costs 4 6) :installs (subvec (second a) 6)))))
  (finally (shutdown-agents)))
