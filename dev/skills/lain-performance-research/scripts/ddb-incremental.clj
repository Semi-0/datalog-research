;; One immutable question per trial. Only the closed arithmetic fixtures
;; below are eligible. No proof or answer leaves that question.
(require '[clojure.java.io :as io] '[clojure.string :as str]
         '[search.adapter :as search] '[search.model :as model]
         '[search.hypotheses :as hypo] '[world.primitives :as world]
         '[propagators.compiler-2.session :as session])

(def inc-ready [:machine :ready 0 :state])
(defn question [header src]
  {:header header :offers (model/implementations src)})

(defn workloads []
  (let [source (slurp (io/resource "examples/open.lain"))
        chain (first (str/split source #"\(console:out"))
        all (str/replace chain "ddb:solve" "ddb:solve-all")
        extra "(define c ((hypo-net 'plus-twelve) [x] (+ x 12)))"
        independent "(ddb:open f g)
          (define left (f 5)) (define result (g 5))
          (<-> left 15) (<-> result 15) (ddb:solve-all result)"
        left "(define f ((hypo-net 'one) [x] (+ x 1)))
              (define f ((hypo-net 'two) [x] (+ x 2)))
              (define f ((hypo-net 'ten) [x] (+ x 10)))"
        right "(define g ((hypo-net 'four) [x] (+ x 4)))
               (define g ((hypo-net 'six) [x] (+ x 6)))
               (define g ((hypo-net 'ten) [x] (+ x 10)))
               (define g ((hypo-net 'triple) [x] (* x 3)))"]
    (array-map
     :first (question chain source)
     :chain (question all (str source extra))
     :hidden (question all (str (str/replace source "(+ x 1)" "(+ (+ x 1) 0)") extra))
     :independent (question independent (str left right))
     :earlier (question independent (str left right "(define f ((hypo-net 'triple) [x] (* x 3)))")))))

(defn restrict-choice [m form]
  ;; The new tuples have exactly the newly appended label at its port.
  ;; Keep all the real guarded closures in the graph for inspection.
  (let [{:keys [name label]} (hypo/candidate form)]
    (-> m
        (assoc-in [:labels name] [label])
        (update :implementations
                #(filterv (fn [x] (or (not= name (second x)) (= x form))) %)))))

(defn ordered-union [m prior new]
  (let [domains (mapv #(mapv second (get-in m [:labels %])) (:choices m))
        rank (fn [tuple] (mapv (fn [v x] (.indexOf ^java.util.List v x)) domains tuple))]
    (vec (sort-by rank (into prior new)))))

(defn importable [s bank]
  (let [w (get-in s [:situation :world])
        allowed (into {} (for [{:keys [cell values]} (:choices s)] [cell (set values)]))]
    (into {} (filter (fn [[row context]]
                       (and (seq row) (every? (fn [[id v]] (contains? (get allowed id) v)) row)
                            (world/current-evidence? (world/network w) context))) bank))))

(defn observe-learning [events saved facts hits]
  ;; A real DDB recovery goes directly to learn-nogood. Resolution also
  ;; visits learn-nogood but cannot export its conclusion to a wider domain.
  (let [failed (volatile! false)]
    (fn [id state]
      (case (get events id)
        :failed (vreset! failed true)
        :learn (when @failed
                 (vreset! failed false)
                 (let [{:keys [literals context]} (:proof state)]
                   ;; Full assignments never match any future slice.
                   (when (< 0 (count literals) (count (:choices state)))
                     (vswap! facts assoc literals context))))
        :reuse (when (contains? saved (get-in state [:proof :literals])) (vswap! hits inc))
        nil))))

(defn revision [job arm m previous form]
  (let [{:keys [env events solve-fn route-fn]} job
        delta? (not= arm :fresh)
        sliced (if delta? (restrict-choice m form) m)
        cur (model/snapshot sliced)
        routed (route-fn env nil cur)
        state (get-in routed inc-ready)
        memory? (= arm :reuse)
        saved (when memory? (importable state (:bank previous)))
        facts (volatile! (:bank previous))
        hits (volatile! 0)
        out (if memory?
              (binding [search/*event* (observe-learning events saved facts hits)]
                (solve-fn (assoc-in routed (into inc-ready [:knowledge :entries]) saved)))
              (solve-fn routed))
        complete (if delta? (ordered-union m (:answers previous) (:answers out)) (:answers out))
        report (assoc out :answers complete)
        _ (model/publish m cur report)]
    (assert (#{:open :satisfied} (:status out)))
    {:m m :bank @facts :answers complete
     :row (assoc (select-keys report [:answers :status :tells :recoveries :pruned])
                 :hits @hits :saved (count saved) :bank (count @facts))}))

(defn stream-trial [job spec arm]
  (let [base (model/watch (get-in job [:env :lib]) (:header spec))]
    (loop [previous {:m base :answers [] :bank {}} xs (:offers spec) trace []]
      (if-let [form (first xs)]
        (let [m (model/offer (:m previous) form)
              step (if (and (not= arm :fresh) (some #(empty? (get-in m [:labels %])) (:choices m)))
                     ;; The product is empty. Keep the newly installed graph,
                     ;; ready for the first offer completing the product.
                     (assoc previous :m m :row {:status :open :answers [] :tells 0 :recoveries 0
                                                :pruned 0 :hits 0 :bank 0 :saved 0})
                     (revision job arm m previous form))
              rows (conj trace (:row step))]
          (if (= :satisfied (:status (:row step))) rows (recur step (next xs) rows)))
        trace))))

(defn aggregate [trace]
  (merge (select-keys (peek trace) [:answers :status :bank])
         (into {} (for [k [:tells :recoveries :pruned :hits]]
                    [k (reduce + (map k trace))]))))

;; Untimed controls. Inspect the actual World at the answer event, before
;; the solver returns to the parent. Replace only ephemeral source IDs.
(defn inspect-answer [state]
  (let [w (get-in state [:situation :world])
        names (get-in state [:test :names])]
    (mapv (fn [{:keys [cell]}]
            (let [{:keys [status value evidence]} (world/observe w cell)]
              (assert (= :ready status))
              (assert (some #(names (:source %)) evidence))
              [value (set (for [{:keys [source timestamp premises-status]} evidence]
                            [(names source :fixed) (:value (world/observe w source)) timestamp premises-status]))]))
          (get-in state [:test :checks]))))

(defn inspect-trial [job spec arm]
  (let [id (:compiler-2/declaration-id (session/binding-value (get-in job [:env :lib]) 'answer))
        answered (volatile! {})
        observed (fn [cur]
                   (let [prior search/*event*
                         inspect (fn [event state]
                                   (prior event state)
                                   (when (= id event)
                                     (let [tuple (mapv (:assignment state) (:outputs state))
                                           support (inspect-answer state)]
                                       (if-let [old (get @answered tuple)]
                                         (assert (and (= arm :fresh) (= old support)))
                                         (vswap! answered assoc tuple support)))))]
                     (binding [search/*event* inspect] ((:solve-fn job) cur))))
        trace (stream-trial (assoc job :solve-fn observed) spec arm)]
    (assert (= (set (:answers (peek trace))) (set (keys @answered))))
    @answered))

(defn check-exhaustion [job]
  ;; f=one cannot reach 15. When f=ten is added the empty resolvent is
  ;; obsolete, even though its fixed observation remains current.
  (let [lib (get-in job [:env :lib])
        {:keys [header offers]} (:independent (workloads))
        old (reduce model/offer (model/watch lib header) [(offers 0) (offers 5)])
        prior (model/snapshot old)
        out ((:solve-fn job) prior)
        wide (model/snapshot (model/offer old (offers 2)))
        s (get-in wide inc-ready)
        other (get-in (model/snapshot (reduce model/offer (model/watch lib header) [(offers 0) (offers 5)])) inc-ready)
        root (get-in s [:situation :world])
        context (get (:knowledge out) {})
        row {(:cell (first (:choices s))) 'one}
        stale (set (map #(update % :timestamp inc) context))]
    (assert (and (= :open (:status out)) (empty? (:answers out)) (seq context)))
    (assert (world/current-evidence? (world/network root) context))
    (assert (empty? (importable s (:knowledge out))))
    (assert (= {row context} (importable s {row context})))
    (assert (empty? (importable s {row stale})))
    (assert (empty? (importable other {row context})))
    (assert (= '[[ten ten]] (:answers ((:solve-fn job) wide))))))

(defn measure-streams [env route-fn tools [order n only]]
  (let [lib (:lib env)
        events (into {} (for [[k name] [[:failed 'ddb] [:learn 'learn-nogood] [:reuse 'reuse-nogood]]]
                          [(:compiler-2/declaration-id (session/binding-value lib name)) k]))
        job {:env env :events events :solve-fn (:solve tools) :route-fn route-fn}
        arms [:fresh :delta :reuse]
        trials (if (= "verify" order) 0 (parse-long (or n "5")))
        cases (filter #(or (nil? only) (= only (name (first %)))) (workloads))]
    (assert (and (#{"normal" "reverse" "verify"} order) (= 3 (count events)) (seq cases)
                 (or (= "verify" order) (pos-int? trials))))
    (when (zero? trials) (check-exhaustion job))
    (doseq [[k spec] cases]
      (when (zero? trials) (assert (apply = (map #(inspect-trial job spec %) arms)) k))
      (let [run #(stream-trial job spec %)
            control (zipmap arms (map run arms))
            observations (fn [a] (mapv #(select-keys % [:answers :status]) (control a)))]
        (assert (apply = (map observations arms)) [k control])
        (let [oracle (case k
                       :first '[[plus-ten triple minus-three]]
                       (:chain :hidden) '[[plus-ten double plus-twelve] [plus-ten triple minus-three]]
                       :independent '[[ten ten] [ten triple]]
                       :earlier '[[ten ten] [ten triple] [triple ten] [triple triple]])]
          (assert (= oracle (:answers (peek (:fresh control)))))
          (assert (= (case k :independent 6 :earlier 8 0) (:hits (aggregate (:reuse control))))))
        (doseq [arm arms] (prn :case k arm (aggregate (control arm))))
        (prn :trace k (mapv (fn [row] (mapv row [:tells :recoveries :hits :bank])) (:reuse control)))
        (flush)
        (when (pos? trials)
          (doseq [i (range -2 trials)
                  arm (take 3 (drop (mod i 3) (cycle (if (= order "reverse") (reverse arms) arms))))]
            (let [start (System/nanoTime)
                  [rows [b cpu]] ((:sample tools) #(run arm))
                  wall (- (System/nanoTime) start)]
              (assert (= rows (control arm)))
              (when (>= i 0) (println "sample" (name k) i (name arm) b cpu wall) (flush)))))))))
measure-streams
