(require '[search.adapter :as s])
(declare root cursor solve gold alloc ^com.sun.management.ThreadMXBean mx plans orig)
(load-file (str (java.io.File. (.getParentFile (java.io.File. *file*)) "ddb-bank.clj")))
(require '[propagators.propagator :as p] '[propagators.graph :as g])
;; Only the outer delta of a settled plan. A fact is indexed by the same ID in
;; both maps. Keep activation opaque, including its captured positional ports.
(defrecord WireFact [inputs outputs name activate])
(defn delta [plan]
  (remove #(contains? (:env root) %) (keys (:env (:network plan)))))
;; Ephemeral table only. Intern singleton endpoint sets within one plan,
;; limiting sharing to the exact same ID object. Retain every original node ID.
(defn endpoints [^java.util.IdentityHashMap table ports]
  (if (= 1 (count ports))
    (or (.putIfAbsent table (first ports) ports) ports)
    ports))
(defn compact [plan]
  (let [network (:network plan)
        table (java.util.IdentityHashMap.)
        env (:env network) graph (:graph network)
        e (transient env) g (transient graph)]
    (reduce-kv
     (fn [_ id v]
       (when (and (p/prop? v) (not (contains? (:env root) id)))
         (let [node (get graph id)
               _ (assert (and (= 2 (count v) (count node)) (nil? (meta node)) (nil? (meta v))))
               fact (->WireFact (endpoints table (:inputs node)) (endpoints table (:outputs node)) (:name v) (:activate v))]
           (assoc! e id fact)
           (assoc! g id fact)))
       nil) nil env)
    (assoc plan :network
           (assoc network :env (with-meta (persistent! e) (meta env)) :graph (with-meta (persistent! g) (meta graph))))))
(defn expand [plan]
  (update plan :network
          (fn [network]
            (reduce (fn [net id]
                      (let [v (get (:env net) id)]
                        (if (instance? WireFact v)
                          (let [node (get (:graph net) id)]
                            (-> net
                                (n/assoc-net-node id (g/node (:inputs node) (:outputs node)))
                                (n/assoc-net-prop id (p/prop (:name v) (:activate v)))))
                          net))) network (delta plan)))))
(defn bank [plans] (assoc cursor ::s/plans [root plans]))
(require '[propagators.semantic-trace.facts :as trace]
         '[propagators.runner :as runner]
         '[propagators.runner-constructor :as rc]
         '[propagators.relationship :as rel])
;; Experimental only. A raw graph observation can expose :activate. A later
;; env-only replacement could stale a graph row. Audit actual dispatches.
(def ^:dynamic *audit* nil)
(defn evaluate [id net {:keys [success fail] :as callbacks}]
  (let [row (get (:graph net) id)]
    (if (instance? WireFact row)
      (try
        (when *audit*
          (assert (identical? (:activate row) (:activate (n/network-env-lookup net id))))
          (vswap! *audit* inc))
        (let [result ((:activate row) (:inputs row) (:outputs row) net)]
          (success {:emitter (rel/node-key [:outer] id) :activation-result result} net))
        (catch Throwable err (fail err)))
      (runner/evaluate-propagator id net callbacks))))
(defn direct [packed]
  (binding [runner/*iterator-factory* #(rc/network-iterator-constructor runner/fifo-task-policy evaluate runner/evaluate-patches)]
    (solve (bank packed))))
(defn audit [plain packed]
  (let [hits (volatile! 0)]
    (doseq [[k plan] plain project [trace/applications trace/copies]]
      (assert (= (project (:network plan) [:outer]) (project (:network (packed k)) [:outer]))))
    (assert (= gold (binding [*audit* hits] (direct packed))))
    (assert (pos? @hits))
    (prn :direct-activations @hits :trace-projections :matched)))

(defn check [plain packed]
  (assert (= plain (update-vals packed expand)))
  (doseq [[k plan] plain id (delta plan)]
    (let [net (:network plan) alt (:network (packed k))
          v (n/network-env-lookup net id) f (n/network-env-lookup alt id)]
      (when (p/prop? v)
        (assert (identical? f (g/get-node (:graph alt) id)))
        (assert (= (p/prop-name v) (p/prop-name f)))
        (assert (identical? (p/prop-f v) (p/prop-f f)))
        (assert (g/node? f)) (assert (p/prop? f)))))
  (assert (= gold (solve (bank packed)))))
(defn sample [f]
  (let [a (alloc) u (.getCurrentThreadCpuTime mx) r (f) v (.getCurrentThreadCpuTime mx) b (alloc)]
    (when (contains? r :status) (assert (= gold r)))
    [(- b a) (- v u)]))
;; Negative control. A graph-only dispatch cannot honor later env-only writes.
(defn replacement-witness [packed]
  (let [[net id] (first (for [plan (vals packed)
                              :let [net (:network plan)]
                              [id row] (:graph net)
                              :when (instance? WireFact row)] [net id]))
        replace-f (constantly :replacement)
        child (n/assoc-net-prop net id (p/prop replace-f))]
    (assert (identical? replace-f (p/prop-f (n/network-env-lookup child id))))
    (assert (not (identical? replace-f (:activate (g/get-node (:graph child) id)))))
    (prn :graph-only-after-env-replacement :stale)))

(defn trial []
  (let [plain @plans packed (update-vals plain compact)
        tasks [#(solve cursor) #(update-vals plain compact) #(solve (bank plain)) #(solve (bank packed)) #(direct packed) #(update-vals packed expand)]]
    (check plain packed)
    (audit plain packed)
    (replacement-witness packed)
    (prn :plans (count plain) :delta (reduce + (map (comp count delta) (vals plain)))
         :facts (count (for [plan (vals packed) v (vals (:env (:network plan))) :when (instance? WireFact v)] v)))
    (dotimes [_ 6] (run! sample tasks))
    (let [data (mapv (fn [i] (let [order (range (count tasks))]
                               (into {} (for [j (if (even? i) order (reverse order))] [j (sample (tasks j))])))) (range 15))]
      (doseq [[j label] (map-indexed vector [:fresh :compact :plain :packed :direct :expand])]
        (prn label :bytes (nth (sort (map #(first (get % j)) data)) 7)
             :cpu-ns (nth (sort (map #(last (get % j)) data)) 7))))
    (check plain packed)))
(def held (atom nil))
(defn live []
  (System/gc)
  (Thread/sleep 120)
  (.getUsed (.getHeapMemoryUsage (java.lang.management.ManagementFactory/getMemoryMXBean))))
(defn retain [cnt]
  (reset! held nil)
  (dotimes [_ 2] (live))
  (let [base (live)]
    (reset! held (vec (repeatedly cnt #(into {} (for [k (keys @plans)] [k (orig root k)])))))
    (live)
    (let [full (live)]
      (swap! held #(mapv (fn [bank] (update-vals bank compact)) %))
      (live)
      (let [packed (live)]
        (reset! held nil)
        (prn :retained cnt :full (quot (- full base) cnt) :packed (quot (- packed base) cnt)
             :difference (quot (- full packed) cnt) :drift (quot (- (live) base) cnt))))))
(try (trial) (retain 4) (retain 12) (finally (shutdown-agents)))
