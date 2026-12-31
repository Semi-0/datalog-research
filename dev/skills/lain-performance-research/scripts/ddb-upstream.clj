;; Local research transport. Worker JVMs accept only numbered, built-in
;; questions. No closures, network handles or executable source on the wire.
(require '[clojure.edn :as edn] '[clojure.java.io :as io] '[clojure.set :as sets]
         '[benchmarks.cases :as cases] '[examples.lain.amb.worker-driver :as pool]
         '[propagators.compiler-2.session :as session]
         '[propagators.semantic-trace.logic :as logic]
         '[search.adapter :as search] '[world.primitives :as world])
(import '[java.util.concurrent TimeUnit])
(def workers [0 1])
(def ready-path [:machine :ready 0 :state])
(defn require! [ok reason] (when-not ok (throw (ex-info reason {}))))

;; Alpha-rename the ordered application occurrences within this question.
;; The same port in two JVMs can have completely different NodeIds.
(defn portable [{:keys [goal layers context]} choices]
  (require! (empty? context) "Only closed questions may cross processes")
  (let [ports (zipmap (map :cell choices) (range))
        ids (zipmap (distinct (for [layer layers row layer k [:to :left :right]] (first (k row)))) (range))
        lookup (fn [m id] (or (m id) (throw (ex-info "Unknown local identity" {}))))
        tag (fn [[id v]] [(lookup ids id) v])
        row (fn [{:keys [to left right decision]}]
              [(tag to) (tag left) (tag right)
               (into {} (map (fn [[k v]] [(lookup ports k) v])) decision)])]
    {:goal (tag goal) :domains (mapv :values choices) :layers (mapv #(mapv row %) layers)}))

(defn shard [layers rank]
  (let [local (for [[stage rows] (map-indexed vector layers)
                    :when (= rank (mod stage (count workers))) row rows] [stage row])]
    {:edge (set (for [[_ [out l r]] local parent [l r]] [out parent]))
     :row (set (for [[stage [out _ _ d]] local] [out stage d]))}))

(defn reduce-rules [rows supported]
  (let [missing (set (for [[_ stage d] rows
                           :when (and (seq d) (not (contains? supported [stage d])))] d))]
    (set (remove (fn [d] (and (= 2 (count d)) (some #(missing (conj {} %)) d))) missing))))

(defn partition-domain [values rank]
  (let [split #(quot (+ (* % (count values)) (dec (count workers))) (count workers))]
    (subvec values (split rank) (split (inc rank)))))

(defn entries [choices blocked]
  (let [ids (mapv :cell choices)]
    (into {} (for [d blocked] [(into {} (for [[i x] d] [(ids i) x])) #{}]))))

(defn install [cur selector rank blocked]
  (let [s (get-in cur ready-path)
        choices (:choices s)
        ids (mapv :cell choices)
        root (get-in s [:knowledge :root-id])
        ports (zipmap ids (repeat {:root-id root :entries {}}))
        index (zipmap ids (range))
        local (reduce (fn [m row]
                        (assoc-in m [(apply max-key index (keys row)) :entries row] #{}))
                      ports (keys (entries choices blocked)))]
    (require! (and (empty? (get-in s [:knowledge :entries]))
                   (= #{:goal :event} (set (keys (:test s))))) "Expected fresh exhaustive question")
    (assoc-in cur ready-path
              (assoc s :ports local :choices
                     (cond-> (mapv #(assoc % :choose selector) choices)
                       rank (update-in [0 :values] partition-domain rank))))))

(defn with-selector [lib]
  (world/source lib "upstream" (slurp (io/file (.getParentFile (io/file *file*)) "ddb-upstream.lain"))))

(defn worker [lib model rules trace]
  (let [selector (session/binding-value lib 'upstream:choose)]
    (loop [job nil]
      (when-let [line (read-line)]
        (let [{:keys [epoch round rank cmd fixture delta blocked]} (edn/read-string line)
              _ (require! (or (= cmd :start)
                              (and job (= [epoch rank round] ((juxt :epoch :rank :round) job))))
                          "Stale worker request")
              [state reply]
              (case cmd
                :start
                (let [cur (search/cursor lib (cases/source (nth cases/cases fixture)))
                      spec (portable (model lib cur) (:choices (get-in cur ready-path)))
                      facts (shard (:layers spec) rank)]
                  [{:cur cur :facts facts :epoch epoch :rank rank :round 1 :wanted #{}}
                   {:spec spec :pid (.pid (java.lang.ProcessHandle/current))}])
                :step
                (let [prior (:wanted job)
                      closure (logic/run (assoc (:facts job) :seed (sets/union prior delta)) rules)
                      known (:wanted closure)
                      fresh (sets/difference known prior delta)]
                  [(assoc job :wanted known :round (inc round))
                   {:fresh fresh :supported (get closure :supported #{})}])
                :solve
                (let [[answer _] (trace (install (:cur job) selector rank blocked) nil)]
                  (require! (#{:unsatisfiable :completed} (:status answer)) "Incomplete branch")
                  [nil (select-keys answer [:answers :tells :recoveries :pruned :jumps])]))]
          (prn (merge reply {:epoch epoch :round round :rank rank}))
          (flush)
          (recur state))))))

(defn launch-mode [script mode]
  (let [args [(str (System/getProperty "java.home") "/bin/java") "-Xmx2g" "-XX:ActiveProcessorCount=2"
              "-cp" (System/getProperty "java.class.path") "clojure.main" script mode]
        proc (.start (.redirectError (ProcessBuilder. ^java.util.List args) java.lang.ProcessBuilder$Redirect/INHERIT))]
    {:process proc :in (io/writer (.getOutputStream proc)) :out (io/reader (.getInputStream proc))}))

(defn stop [{:keys [process in out]}]
  (try (.close in) (catch java.io.IOException _ nil))
  (when-not (.waitFor process 3 TimeUnit/SECONDS) (.destroyForcibly process))
  (.close out))

(defn barrier [epoch round replies]
  (require! (and (= (count replies) (count workers))
                 (= (set workers) (set (map :rank replies)))
                 (every? #(= [epoch round] ((juxt :epoch :round) %)) replies))
            "Incomplete, duplicate or stale round")
  (sort-by :rank replies))

(defn exchange [executor procs epoch round request]
  (barrier epoch round
           (pool/dispatch executor workers
                          (fn [rank]
                            (let [{:keys [in out]} (procs rank)]
                              (.write in (str (pr-str (assoc request :epoch epoch :round round :rank rank)) "\n"))
                              (.flush in)
                              (let [reply (deref (future (.readLine out)) 90000 nil)]
                                (require! reply "Worker timed out or exited")
                                (edn/read-string reply)))))))

(defn check-barrier []
  (let [[a b :as good] (mapv #(hash-map :epoch 7 :round 1 :rank %) workers)]
    (require! (= good (barrier 7 1 [b a])) "Order-dependent barrier")
    (doseq [xs [[a] [b b] [a (assoc b :epoch 6)] [a (assoc b :round 0)]]]
      (require! (try (barrier 7 1 xs) false (catch clojure.lang.ExceptionInfo _ true))
                "Accepted an invalid barrier"))))

(defn infer [exchange spec]
  (let [rows (apply sets/union (map #(:row (shard (:layers spec) %)) workers))]
    (loop [round 1 delta #{[(:goal spec)]} seen #{} early nil]
      (require! (<= round (inc (reduce + (map count (:layers spec))))) "No fixed point")
      (let [replies (exchange round {:cmd :step :delta delta})
            reached (sets/union seen delta)
            next-delta (sets/difference (apply sets/union (map :fresh replies)) reached)
            supported (apply sets/union (map :supported replies))
            ;; Negative control only. Never send these rules to a selector.
            premature (or early (reduce-rules rows supported))]
        (if (seq next-delta)
          (recur (inc round) next-delta reached premature)
          {:blocked (reduce-rules rows supported) :premature premature
           :wanted reached :supported supported :rounds round})))))

(defn verify-question [executor procs lib model rules repair-test {:keys [trace amb-table]} i]
  (let [fixture (cases/cases i)
        cur (search/cursor lib (cases/source fixture))
        state (get-in cur ready-path)
        choices (:choices state)
        spec (portable (model lib cur) choices)
        send-round (partial exchange executor procs (random-uuid))
        initial (send-round 0 {:cmd :start :fixture i})
        _ (require! (and (= 2 (count (set (map :pid initial)))) (every? #(= spec (:spec %)) initial))
                    "Workers disagree about source identity or facts")
        {:keys [wanted rounds blocked supported premature]} (infer send-round spec)
        full (apply merge-with sets/union (map #(shard (:layers spec) %) workers))
        ref (logic/run (assoc full :seed #{[(:goal spec)]}) rules)
        _ (require! (= wanted (:wanted ref)) "Reachability mismatch")
        _ (require! (= supported (get ref :supported #{})) "Support mismatch")
        _ (require! (= blocked (reduce-rules (:row full) (:supported ref))) "Wrong exclusions")
        replies (send-round (inc rounds) {:cmd :solve :blocked blocked})
        actual (vec (mapcat :answers replies))
        expected (cases/oracle fixture)
        [stock before] (trace cur nil)
        [central shared] (trace cur (entries choices blocked))
        [local after] (trace (install cur (session/binding-value lib 'upstream:choose) nil blocked) nil)
        sound? #(cases/sound? {:outputs (:outputs state) :knowledge (entries choices %)} expected)
        counts (mapv :tells replies)]
    (require! (= actual (:answers stock) (:answers central) (:answers local) expected) "Wrong or repeated answers")
    (require! (= (:status stock) (:status central) (:status local)) "Different completion")
    (require! (= after shared (select-keys before (keys after))) "Different surviving observations")
    (require! (sound? blocked) "Pruned a valid answer")
    (when (= :pythagorean (:case fixture))
      (require! (and (not (sound? premature)) (= [3 3] counts)
                     (= [[[3 4 5]] [[4 3 5]]] (mapv :answers replies))) "Expected separate witnesses"))
    (prn (:case fixture) :pids (mapv :pid initial) :rounds rounds :rules (count blocked)
         :premature-sound (sound? premature)
         :children [(:tells stock) (:tells central) (:tells local) counts]
         :answers (count actual) :branches (mapv #(select-keys % [:tells :pruned :recoveries :jumps]) replies))
    (flush)
    (repair-test fixture choices (amb-table choices (entries choices blocked)))))

(fn [lib model rules mode script tools]
  (let [lib (with-selector lib)]
    (if (= mode "upstream-worker")
      (worker lib model rules (:trace tools))
      (let [repair-test (load-file (str (io/file (.getParentFile (io/file script)) "ddb-amb.clj")))
            executor (pool/pool 2)
            procs (atom [])]
        (try
          (check-barrier)
          (doseq [_ workers] (swap! procs conj (launch-mode script "upstream-worker")))
          (doseq [i (range (count cases/cases))] (verify-question executor @procs lib model rules repair-test tools i))
          (finally (run! stop @procs) (pool/close! executor)))))))
