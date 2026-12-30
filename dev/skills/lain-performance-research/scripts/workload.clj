;; Separate process per trial arm. Only measured batches exchange :ready and go.
(def here (.getParentFile (.getAbsoluteFile (java.io.File. *file*))))
(def mode (first *command-line-args*))
(when (= mode "suite")
  (require '[run-tests :as run])
  (let [[_ lo hi] *command-line-args*
        namespaces (vec (distinct @(resolve 'run-tests/production-test-namespaces)))
        start (min (count namespaces) (parse-long lo))
        end (min (count namespaces) (parse-long hi))]
    (prn :shard start end (count namespaces))
    (doseq [ns-sym (subvec namespaces start end)]
      ((resolve 'run-tests/run-suite) ns-sym :production))
    (prn :complete (- end start)))
  (shutdown-agents)
  (System/exit 0))

(require '[search.adapter :as s])
(import '[java.lang.management ManagementFactory])
(def ^com.sun.management.ThreadMXBean clock (ManagementFactory/getThreadMXBean))
(def tid (.getId (Thread/currentThread)))
(defn alloc ^long [] (.getThreadAllocatedBytes ^com.sun.management.ThreadMXBean clock (long tid)))
(defn cpu [] (.getCurrentThreadCpuTime clock))
(defn finish [c]
  (loop [c c i 0]
    (if (= :running (get-in c [:machine :status])) (recur (s/step c) (inc i))
        (do (assert (= 50 i)) (assert (nil? (::s/plans c))) (assert (= [[4]] (get-in c [:machine :done :answers]))) c))))
(require '[propagators.compiler-2.main :as m] '[propagators.network-builder :as nb] '[propagators.network :as n] '[propagators.propagator :as p] '[propagators.ids :as ids])
(def add (p/primitive-propagator '+ +))
(require '[tests.ddb-test :as d] '[propagators.compiler-2.runtime.application :as app] '[clojure.test :as t])
(def root (m/compile-source "99"))
(def base (nb/run-propagators (:net root) (:props root)))
(defn on-root [src]
  (let [r (m/compile-source src (:env root) {:net base})]
    [(nb/run-propagators (:net r) (:props r)) (:cell r)]))
(def expr "(network [x y] (* (+ x y) 4))")
(defn build [add?]
  (let [a (ids/new-node-id) na (nb/install-cell base a 1 1)]
    (if add?
      (let [b (ids/new-node-id) out (ids/new-node-id)
            g (-> na (nb/install-cell b 2 2) (nb/install-cell out))
            [id h] (nb/install-propagator g (add a b out))]
        [(nb/run-propagators h [id]) out])
      [na a])))
(defn verify [v [g out]] (assert (= v (n/network-cell-strongest g out))))

(require '[benchmarks.cases :as cases] '[clojure.java.io :as io] '[propagators.compiler-2.model.env.index :as idx] '[propagators.datastructures.compound-object :as obj])
(require '[benchmarks.first-answer :as fa] '[benchmarks.cases :as cases] '[benchmarks.measure :as measure] '[search.adapter :as search])
(when (= mode "verify")
  (load-file (str (java.io.File. here "reflective-writes.clj")))
  (let [[g out] (on-root (str "(" expr " 1 2)"))
        {:keys [frame-id captured-environment-id argument-ids]} (app/application-topology-for-result g out)
        frame (n/network-cell-strongest g frame-id)
        local (idx/lexical-binding-id g 'x frame-id)]
    (prn :reflection (n/network-cell-strongest g out)
         :parent (= captured-environment-id (idx/runtime-topology-value g [:frame frame-id :parent-id]))
         :indexed (when local (n/network-cell-strongest g local))
         :declared (count (obj/accessor-declarations-for g frame-id))
         :raw-symbol (contains? (obj/accessor-declarations-for g frame-id) 'x)
         :args (mapv #(n/network-cell-strongest g %) argument-ids)))
  (def lib (s/prepare))
  (doseq [[lab src expected] (concat (for [c cases/cases] [(:case c) (cases/source c) (set (cases/oracle c))])
                                     [[:chain (slurp (io/resource "examples/hypotheses.lain")) '#{[plus-ten triple minus-four]}]
                                      [:skip "(ddb:solve '[(define a ((hypo-net 'one) [x] (+ x 1))) (define a ((hypo-net 'two) [x] (+ x 2))) (define unused ((hypo-net 'red) [x] x)) (define unused ((hypo-net 'blue) [x] x)) (require (= (a 0) 2))])" '#{[two red] [two blue]}]])]
    (try
      (let [c (s/cursor lib src) [m es] (@#'d/finish-cursor c) r (:done m)
            trace (mapv (fn [[e state actions observations]]
                          [(= :schedule e) (when (map? state) (select-keys state [:jumps :recoveries :tells :answers]))
                           (mapv #(if (map? %) (:op %) %) actions)
                           (mapv #(if (map? %) (:status %) %) observations)]) es)]
        (prn :case lab (= expected (set (:answers r))) (count es) (select-keys r [:status :tells :recoveries :jumps :pruned]) (hash trace) trace)
        (flush))
      (catch Throwable t (throw (ex-info "DDB fixture failed" {:case lab} t)))))
  (doseq [k '[propagators.compiler-2-live-environment-test propagators.compound-object-network-slot-test propagators.compiler-2-application-runtime-test tests.ddb-test tests.flow-test tests.search-test tests.world-test]]
    (require k) (prn :tests k (t/run-tests k)) (flush)))
(when (= mode "speed")
  (def cursor (s/cursor (s/prepare) "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))"))
  (def golden (first (@#'d/finish-cursor cursor)))
  (defn trial [f batch]
    (let [a (alloc) u (cpu) r (loop [i (dec batch)] (let [result (f)] (if (zero? i) result (recur (dec i)))))
          v (cpu) b (alloc)]
      [r (quot (- b a) batch) (quot (- v u) batch)]))
  (doseq [[label f check batch n] [[:b1 #(build false) #(verify 1 %) 2500 24]
                                   [:b3 #(build true) #(verify 3 %) 500 24]
                                   [:c1 #(on-root "1") #(verify 1 %) 250 24]
                                   [:c3 #(on-root "(+ 1 2)") #(verify 3 %) 30 24]
                                   [:app #(on-root "((network [x y] (* (+ x y) 4)) 1 2)") #(verify 12 %) 3 24]
                                   [:ddb #(finish cursor) #(assert (= golden (:machine %))) 1 12]]]
    (dotimes [_ (if (= label :ddb) 6 14)] (check (first (trial f batch))))
    (dotimes [i n]
      (prn :ready label i) (flush)
      (assert (= "go" (read-line)))
      (let [[r bytes nanos] (trial f batch)]
        (check r) (prn :row label i bytes nanos) (flush)))))
(when (= mode "triple")
  (let [fixture (first cases/cases)
        arm (measure/additive (search/question (search/prepare) (fa/source fixture)))
        expected (clojure.edn/read-string (slurp (java.io.File. here "../fixtures/first-triple.edn")))
        clock ^com.sun.management.ThreadMXBean (java.lang.management.ManagementFactory/getThreadMXBean)]
    (doseq [i (range -2 5)]
      (when (>= i 0) (prn :ready :triple i) (flush) (assert (= "go" (read-line))))
      (let [t (.getCurrentThreadCpuTime clock)
            {:keys [metrics result]} (measure/sample arm)
            elapsed (- (.getCurrentThreadCpuTime clock) t)]
        (fa/check fixture arm result)
        (assert (= expected (select-keys result [:status :answers :tells :recoveries :jumps :pruned :tree])))
        (prn :matched (:answers result) (:tells result) (:recoveries result) (:ms metrics))
        (when (>= i 0) (prn :row :triple i (:allocated-bytes metrics) elapsed) (flush))))))
(shutdown-agents)
