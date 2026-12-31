;; Read two complete stdout logs. Timing, PIDs and UUIDs are never replay keys.
(require '[clojure.edn :as edn] '[clojure.string :as str])
(defn replay [path]
  (let [rows (mapv edn/read-string (filter #(str/starts-with? % "{:mode ") (str/split-lines (slurp path))))
        groups (group-by (juxt :fixture :mode) rows)]
    (assert (= 280 (count rows)))
    (doseq [fixture [:pythagorean :irrelevant :unsatisfiable :disjunction :multiple :consistent :slice :partial]
            mode [:structural :upstream :split :silent :relay]]
      (let [xs (groups [fixture mode])]
        (assert (= 7 (count xs)))
        (assert (= (set (range 3 10)) (set (map :round xs))))
        (assert (= #{0 1} (set (map :lead xs))))
        (assert (every? #(and (= 3 (count (:cost %))) (every? pos-int? (:cost %))) xs))))
    groups))
(defn median [xs]
  (let [v (vec (sort xs)) i (quot (count v) 2)]
    (/ (+ (v i) (v (- (count v) i 1))) 2.0)))
(defn statistics [xs]
  (mapv #(/ (median %) 1e6) (apply map vector (map :cost xs))))
(defn logical [rows]
  (set (map #(dissoc % :cost :round) rows)))

(let [[a b] (mapv replay *command-line-args*)]
  (assert (= (set (keys a)) (set (keys b))))
  (doseq [k (sort (keys a))]
    (assert (= (logical (a k)) (logical (b k))) (str "Different work at " k))
    (let [[mb cpu wall] (statistics (concat (a k) (b k)))
          [x y] (sort (map #(second (statistics %)) [(a k) (b k)]))]
      (println (first k) (second k)
               (format "%.1f MB %.1f ms CPU [%.1f,%.1f] %.1f ms wall" mb cpu x y wall)))))
