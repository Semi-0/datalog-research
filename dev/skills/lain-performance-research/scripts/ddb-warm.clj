(require '[search.adapter :as s])
(declare root cursor solve gold alloc ^com.sun.management.ThreadMXBean mx plans classifier)
(load-file (str (java.io.File. (.getParentFile (java.io.File. *file*)) "ddb-bank.clj")))
(def variants [cursor (assoc cursor ::s/plans [root (select-keys @plans [classifier])]) (assoc cursor ::s/plans [root @plans])])
(defn sample [c]
  (let [a (alloc) u (.getCurrentThreadCpuTime mx) r (solve c) v (.getCurrentThreadCpuTime mx) b (alloc)]
    (assert (= gold r)) [(- b a) (- v u)]))
(try
  (dotimes [_ 5] (run! sample variants))
  (let [data (mapv (fn [i] (let [order (if (even? i) [0 1 2] [2 1 0])]
                             (into {} (for [j order] [j (sample (variants j))])))) (range 11))]
    (doseq [j (range 3)]
      (prn :reused (count (second (::s/plans (variants j)))) :bytes (nth (sort (map #(first (get % j)) data)) 5)
           :cpu-ns (nth (sort (map #(last (get % j)) data)) 5))))
  (finally (shutdown-agents)))
