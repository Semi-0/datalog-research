;; Run in an isolated JVM. This observes the selected four-choice fixture.
(require '[clojure.java.shell :as shell] '[clojure.java.io] '[clojure.string]
         '[propagators.application :as app]
         '[propagators.gur.flat :as flat]
         '[search.adapter :as search])
(def allocation-bean (java.lang.management.ManagementFactory/getThreadMXBean))
(defn allocated ^long [] (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean allocation-bean))
(def source "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))")
(def cursor (search/cursor (search/prepare) source))
(defn solve []
  (loop [c cursor steps 0]
    (cond
      (not= :running (get-in c [:machine :status]))
      (do (assert (= 50 steps)) (assert (= [[4]] (get-in c [:machine :done :answers]))) (:machine c))
      (>= steps 50) (throw (ex-info "Unexpected search length" {}))
      :else (recur (search/step c) (inc steps)))))
(def original @#'flat/apply-closure-activation)
(def rows (volatile! []))
(defn watch-application [cid arguments result key]
  (let [f (original cid arguments result key)]
    (fn [x y g]
      (let [a (allocated) r (f x y g) b (- (allocated) a)]
        (when-not (vector? r) (throw (ex-info "Unexpected return shape" {})))
        (when (seq r)
          (let [label (:gur.flat/name (app/cell-strongest-or-nothing g cid))
                kind (if (vector? label) (first label) label)]
            (vswap! rows conj [kind key b])))
        r))))
(defn git [& args]
  (let [{:keys [exit out]} (apply shell/sh "git" args)]
    (when-not (zero? exit) (throw (ex-info "Cannot identify checkout" {})))
    (clojure.string/trim out)))
(try
  (when-not (pos? (allocated)) (throw (ex-info "Thread allocation counter unavailable" {})))
  (let [reference (solve)]
    (dotimes [_ 5] (assert (= reference (solve))))
    (with-redefs-fn {#'flat/apply-closure-activation watch-application}
      (fn [] (dotimes [_ 3] (vreset! rows []) (assert (= reference (solve))))))
    (let [driver (clojure.java.io/resource "search/adapter.clj")
          driver-dir (when (= "file" (.getProtocol driver))
                       (str (.getParentFile (clojure.java.io/file driver))))
          _ (when-not driver-dir (throw (ex-info "Need a checked out search adapter" {})))
          index (zipmap (distinct (map second @rows)) (range))
          facts {:schema 1 :workload source :boundary :productive-flat-gur-callbacks
                 :revision (git "rev-parse" "HEAD") :dirty (boolean (seq (git "status" "--porcelain")))
                 :driver (git "-C" driver-dir "rev-parse" "HEAD")
                 :driver-dirty (boolean (seq (git "-C" driver-dir "status" "--porcelain" "--" "..")))
                 :event-count (count @rows)
                 :java (System/getProperty "java.version") :answer (get-in reference [:done :answers])
                 :events (mapv (fn [[k id b]] [k (index id) b]) @rows)}]
      (when (empty? @rows) (throw (ex-info "No callback events captured" {})))
      (prn facts)))
  (finally (shutdown-agents)))
