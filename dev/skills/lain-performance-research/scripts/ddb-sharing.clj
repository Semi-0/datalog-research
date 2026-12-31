;; One isolated driver per JVM. Only EDN messages cross the two local pipes.
(require '[clojure.java.io :as io] '[clojure.edn :as edn]
         '[benchmarks.cases :as cases] '[search.adapter :as search]
         '[examples.lain.amb.enumeration-data :as data]
         '[propagators.compiler-2.session :as session]
         '[propagators.experimental.amb.observation :as obs]
         '[propagators.experimental.amb.publication :as pub]
         '[propagators.helpers.task-queue :as tq]
         '[propagators.ids :as ids] '[propagators.network-builder :as nb]
         '[propagators.propagator :as prop] '[propagators.runner :as runner]
         '[propagators.semantic-trace.logic :as logic])
(def directory (.getParentFile (io/file *file*)))
(declare demand-rules model solve sample ready-path require! portable shard reduce-rules
         partition-domain entries install with-selector launch-mode stop)
(binding [*command-line-args* ["library"]]
  (load-file (str (io/file directory "ddb-numeric.clj"))))
(load-file (str (io/file directory "ddb-upstream.clj")))

(def questions
  (into cases/cases
        [{:case :slice :n 3 :expr "(= a 3)" :valid? (fn [a _ _] (= a 3))}
         {:case :partial :n 3 :expr "(= b (* b c))" :valid? (fn [_ b c] (= b (* b c)))}]))

;; In this restricted model every domain read contributes its own leaf
;; layer, even when the parent transition loses the correlation.
(defn independent? [spec]
  (not-any? #(contains? (last %) 0) (mapcat identity (:layers spec))))

(defn prepare-job [lib fixture rank epoch]
  (let [cur (search/cursor lib (cases/source fixture))
        choices (:choices (get-in cur ready-path))
        spec (portable (model lib cur) choices)
        db (merge-with into (shard (:layers spec) 0) (shard (:layers spec) 1))
        live (logic/run (assoc db :seed #{[(:goal spec)]}) demand-rules)
        blocked (reduce-rules (:row db) (:supported live))]
    (require! (every? #(seq (partition-domain (first (:domains spec)) %)) [0 1]) "Empty slice")
    {:spec spec :rank rank :epoch epoch :cur cur :choices choices :blocked blocked
     :independent (independent? spec) :selector (session/binding-value lib 'upstream:choose)
     :learn (session/binding-value lib 'learn-nogood)}))

(defn export-facts [{:keys [epoch rank choices independent]} result]
  (let [ports (zipmap (map :cell choices) (range))]
    (if independent
      (into #{} (for [[row context] (:knowledge result)
                      :when (and (= #{} context) (every? ports (keys row))
                                 (not (contains? row (:cell (first choices)))))]
                  {:epoch epoch :from rank :kind :failure :context context
                   :literals (into {} (map (fn [[id v]] [(ports id) v])) row)}))
      #{})))

(defn admissible? [{:keys [epoch rank independent spec]} f]
  (let [row (:literals f)]
    (and independent (= epoch (:epoch f)) (= (- 1 rank) (:from f))
         (= :failure (:kind f)) (= #{} (:context f)) (map? row)
         (every? (fn [[i v]] (and (pos-int? i) (some #{v} (get (:domains spec) i)))) row))))

;; A certified empty conjunction follows the driver's own Lain learning
;; continuation. No host-generated answer or fabricated failure observation.
(defn receive-proofs [{:keys [choices learn]} cursor rows]
  (if (contains? rows {})
    (update-in cursor ready-path
               (fn [s] (assoc s :next learn
                              :proof {:kind :failure :root-id (get-in s [:knowledge :root-id])
                                      :literals {} :context #{}})))
    (assoc-in cursor (into ready-path [:knowledge :entries]) (entries choices rows))))

(defn stage [label input output f]
  (prop/construct-propagator
   label
   (pub/lift
    (fn [_ _ net]
      (let [x (obs/cell-base net input)
            y (f net x)]
        [(pub/snapshot-message net output y)])))
   [input] [output]))

(defn branch [{:keys [cur selector rank blocked]}]
  (install cur selector rank blocked))

(defn peer [job incoming]
  (let [[inbox known result outbox :as cells] (vec (repeatedly 4 ids/new-node-id))
        receive (stage ::join inbox known
                       (fn [net xs] (into (data/retained-set net known)
                                          (comp (filter #(admissible? job %)) (map :literals)) xs)))
        search (stage ::search known result
                      (fn [_ rows] (solve (receive-proofs job (branch job) rows))))
        publish (stage ::publish result outbox (fn [_ answer] (export-facts job answer)))
        [start n] (receive (data/seed-snapshot (nb/install-cells cells) inbox incoming))
        [_ n] (search n)
        [_ n] (publish n)
        settled (runner/run-network (tq/into-queue [start]) n)
        net (:network settled)]
    (when-let [error (:error settled)] (throw error))
    (require! (= :completed (:status settled)) "Fact network did not settle")
    [(obs/cell-base net result) (data/retained-set net outbox) (data/retained-set net known)]))

(defn run-arm [{:keys [cur choices selector blocked] :as job} arm incoming]
  (let [[result facts accepted]
        (case arm
          :structural [(solve (assoc-in cur (into ready-path [:knowledge :entries]) (entries choices blocked)))]
          :upstream [(solve (install cur selector nil blocked))]
          :split [(solve (branch job))]
          :peer (peer job incoming))]
    (require! (#{:completed :unsatisfiable} (:status result)) "Unfinished search")
    (assoc (select-keys result [:tells :recoveries :answers :status :pruned])
           :facts facts :accepted accepted)))

(defn serve [lib]
  (loop [job nil]
    (when-let [line (read-line)]
      (let [{:keys [cmd epoch rank fixture arm incoming]} (edn/read-string line)
            next-job (if (= cmd :start) (prepare-job lib (questions fixture) rank epoch) job)]
        (require! (= [epoch rank] ((juxt :epoch :rank) next-job)) "Wrong question or worker")
        (prn (if (= cmd :start)
               (select-keys next-job [:spec :blocked :independent])
               (sample #(run-arm next-job arm incoming))))
        (flush)
        (recur next-job)))))

(defn send-to [{:keys [in]} msg]
  (.write in (str (pr-str msg) "\n"))
  (.flush in))
(defn read-from [{:keys [out]}]
  (let [line (.readLine out)]
    (require! line "Worker exited")
    (edn/read-string line)))

(defn trial [workers epoch mode lead]
  (let [other (- 1 lead)
        issue (fn [rank arm xs]
                (send-to (workers rank) {:cmd :search :epoch epoch :rank rank :arm arm :incoming xs}))
        full? (#{:structural :upstream} mode)
        arm (case mode (:relay :silent) :peer mode)
        _ (issue lead arm [])
        _ (when (= :split arm) (issue other arm []))
        a (read-from (workers lead))]
    (if full?
      [a]
      (do
        (when (= :peer arm)
          (issue other arm (if (= mode :relay) (get-in a [0 :facts]) [])))
        (let [b (read-from (workers other))]
          (if (zero? lead) [a b] [b a]))))))

(defn measure [workers epoch mode lead expected]
  (let [start (System/nanoTime)
        [responses parent-cost] (sample #(trial workers epoch mode lead))
        wall (- (System/nanoTime) start)
        results (mapv first responses)
        total (reduce #(mapv + %1 %2) parent-cost (map second responses))
        counts (mapv :tells results)]
    (require! (= expected (vec (mapcat :answers results))) "Answer order, coverage or duplication changed")
    (doseq [r results]
      (require! (= (:status r) (if (seq (:answers r)) :completed :unsatisfiable)) "Wrong branch status")
      (doseq [fact (:facts r)]
        (require! (cases/sound? {:outputs [0 1 2] :knowledge {(:literals fact) #{}}} expected)
                  "Exported a false global fact")))
    (when (= mode :relay)
      (require! (= (set (map :literals (:facts (results lead)))) (:accepted (results (- 1 lead))))
                "Dropped or widened a fact"))
    {:mode mode :cost (conj total wall) :counts counts :recoveries (mapv :recoveries results)
     :shared (when (= mode :relay) (:accepted (results (- 1 lead))))}))

(def arms [:structural :upstream :split :silent :relay])

(defn verify-replay [workers epoch fixture]
  ;; Replayed delivery, reordering and malformed rows must be harmless.
  (let [rows #{{1 1 2 2} {1 1 2 3}}
        [a b] (map #(hash-map :kind :failure :context #{} :epoch epoch :from 0 :literals %) rows)
        forged (assoc a :literals {})
        junk [(assoc forged :epoch (random-uuid)) (assoc forged :from 1)
              (assoc forged :context #{:stale}) (assoc forged :kind :answer)
              (assoc a :literals {0 1}) (assoc a :literals {1 999})]
        worker (workers 1)]
    (doseq [xs [[a b] (into [b a b a] junk)]]
      (send-to worker {:cmd :search :epoch epoch :rank 1 :arm :peer :incoming xs})
      (let [[r] (read-from worker)]
        (require! (and (= rows (:accepted r)) (zero? (:recoveries r))
                       (= (vec (filter #(= 3 (first %)) (cases/oracle fixture))) (:answers r)))
                  "Delivery changed a worker result")))))

(defn check-one [workers i mode]
  (let [epoch (random-uuid) fixture (questions i)]
    (doseq [rank [0 1]]
      (send-to (workers rank) {:cmd :start :epoch epoch :rank rank :fixture i}))
    (let [[x y] (mapv read-from workers)]
      (require! (= x y) "Incompatible worker graphs")
      (prn (:case fixture) :independent (:independent x) :rules (count (:blocked x))))
    (let [expected (cases/oracle fixture)
          verify? (= mode "verify")
          order (if (= mode "reverse") (reverse arms) arms)]
      (when (and verify? (= i 7)) (verify-replay workers epoch fixture))
      (doseq [n (range (if verify? 2 10))
              arm (take (count arms) (drop n (cycle order)))]
        (let [lead (mod (+ n (if (= mode "reverse") 1 0)) 2)
              result (measure workers epoch arm lead expected)]
          (when (= :relay arm)
            (case (:case fixture)
              :unsatisfiable (require! (and (= #{{}} (:shared result))
                                            (= 0 (get-in result [:counts (- 1 lead)]))
                                            (= 4 (get-in result [:counts lead]))) "Repeated failure")
              :slice (require! (empty? (:shared result)) "Local exhaustion escaped")
              :partial (require! (and (= #{{1 1 2 2} {1 1 2 3}} (:shared result))
                                      (= 0 (get-in result [:recoveries (- 1 lead)]))) "Lost pair")
              nil))
          (when (or verify? (>= n 3))
            (prn (assoc result :fixture (:case fixture) :round n :lead lead)) (flush)))))))

(try
  (if (= "share-worker" (first *command-line-args*))
    (serve (with-selector (search/prepare)))
    (let [a (launch-mode *file* "share-worker")]
      (try
        (let [b (launch-mode *file* "share-worker")]
          (try
            (let [mode (or (first *command-line-args*) "verify")]
              (require! (#{"normal" "reverse" "verify"} mode) "Unknown run mode")
              (doseq [i (if (= mode "reverse") [5 4 3 1 0 7 6 2] [2 6 7 0 1 3 4 5])]
                (check-one [a b] i mode)))
            (finally (stop b))))
        (finally (stop a)))))
  (finally (shutdown-agents)))
