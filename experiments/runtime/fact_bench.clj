(ns experiments.runtime.fact-bench
  "Small paired JVM experiment. All timings exclude JVM startup."
  (:require [experiments.runtime.fact-network :as f]
            [propagators.message :refer [message]])
  (:import [java.lang.management ManagementFactory]
           [com.sun.management ThreadMXBean]))

(def ^ThreadMXBean clock (ManagementFactory/getThreadMXBean))

(defn measure [work reps]
  (let [a (.getCurrentThreadAllocatedBytes clock)
        b (.getCurrentThreadCpuTime clock)
        start (System/nanoTime)
        answer (loop [i reps]
                 (let [result (work)]
                   (if (= i 1) result (recur (dec i)))))
        wall (- (System/nanoTime) start)
        cpu (- (.getCurrentThreadCpuTime clock) b)
        allocated (- (.getCurrentThreadAllocatedBytes clock) a)]
    {:answer answer :bytes (quot allocated reps) :cpu (quot cpu reps) :wall (quot wall reps)}))

(defn median [xs] (nth (sort xs) (quot (count xs) 2)))

(defn paired [size phase reps baseline candidate expected]
  (let [pairs (mapv (fn [i]
                      (let [order (if (even? i) [baseline candidate] [candidate baseline])
                            pair (mapv #(measure % reps) order)]
                        (assert (every? #(= expected (:answer %)) pair))
                        (mapv #(dissoc % :answer) (if (even? i) pair (rseq pair)))))
                    (range 36))
        rows (drop 12 pairs)]
    (prn size phase
         (mapv (fn [arm]
                 (mapv (fn [metric] (median (map #(get-in % [arm metric]) rows)))
                       [:bytes :cpu :wall])) [0 1])
         :wins (mapv (fn [metric]
                       (count (filter #(< (get-in % [1 metric]) (get-in % [0 metric])) rows)))
                     [:bytes :cpu]))))

(defn chain [size]
  (let [cells (f/fresh (inc size))
        props (f/fresh size)
        rules (into {} (map-indexed (fn [i p] [p [:add [(cells i) (cells i)] [(cells (inc i))]]]) props))
        target (peek cells)
        input [(message (first cells) 1)]
        answer (bit-shift-left 1 size)
        readout #(f/strongest (f/feed % input) target)
        ordinary (f/expanded cells rules)
        compact (f/facts cells rules)
        reps (quot 600 size)]
    (dotimes [_ (quot 24000 size)]
      (assert (= answer (readout (f/expanded cells rules)) (readout (f/facts cells rules)))))
    ;; Both start with the same IDs, ordered rule rows and input messages.
    (paired size :build reps #(count (:env (f/expanded cells rules)))
            #(let [n (f/facts cells rules)] (+ (count (:env n)) (count (f/rows n)))) (inc (* 2 size)))
    (paired size :execute reps #(readout ordinary) #(readout compact) answer)
    (paired size :build-and-run reps #(readout (f/expanded cells rules))
            #(readout (f/facts cells rules)) answer)
    (paired size :point-query reps #(f/reachable? ordinary (first cells) target)
            #(f/reachable? compact (first cells) target) true)
    (let [work #(count (f/reaches compact))
          samples (mapv (fn [_] (measure work 1)) (range 15))]
      (assert (every? #(= (quot (* size (inc size)) 2) (:answer %)) samples))
      (prn size :all-pairs (mapv #(median (map % (drop 6 samples))) [:bytes :cpu :wall])))))

(defn -main [& [order]]
  (try
    (prn :units [:bytes :cpu-ns :elapsed-ns] :arms [:expanded :facts] :win-counts [:bytes :cpu])
    (doseq [size (if (= "reverse" order) [16 3] [3 16])] (chain size))
    (finally (shutdown-agents))))
