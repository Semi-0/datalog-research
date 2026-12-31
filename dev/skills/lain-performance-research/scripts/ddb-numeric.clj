;; Research JVM only. Analyze a fresh stock finite-domain question. No
;; access to the oracle or source text is needed to derive the rules.
(require '[clojure.java.io :as io] '[benchmarks.cases :as cases]
         '[propagators.compiler-2.runtime.application :as app]
         '[propagators.compiler-2.session :as session]
         '[propagators.experimental.amb.contracts :as contracts]
         '[propagators.experimental.amb.learning :as learning]
         '[propagators.experimental.amb.policy :as policy]
         '[propagators.datastructures.support-collection :as collection]
         '[propagators.semantic-trace.logic :as logic]
         '[propagators.ids :as ids]
         '[world.primitives :as world] '[search.adapter :as search] '[search.proof :as proof])
(def path [:machine :ready 0 :state])
(defn small? [v] (and (int? v) (<= -1000000 v 1000000)))
(def operations {'+ + '- - '* * '= = '< < '> > '<= <= '>= >=
                 'and (fn [x y] (and x y)) 'or (fn [x y] (or x y))})
(defn unsupported [reason] (throw (ex-info "No finite summary" {::reason reason})))
(defn guard [pred reason] (when-not pred (unsupported reason)))
(defn evaluate [op x y]
  (guard (if (#{'and 'or} op) (every? boolean? [x y]) (every? small? [x y])) :type)
  (let [v ((operations op) x y)]
    (guard (or (boolean? v) (small? v)) :range) v))
(defn leaf [id xs]
  {:outputs (mapv (fn [x] [x {id x}]) xs)
   :layers [(mapv (fn [x] (let [tag [id x]] {:to tag :left tag :right tag :decision {id x}})) xs)]})
;; Discard correlations beyond a single source when passing a projection
;; upwards. This can admit extra paths. It cannot exclude a real witness.
(defn combine [budget id op [l r] a b]
  (guard (not (neg? (vswap! budget - (* (count (:outputs a)) (count (:outputs b)))))) :budget)
  (let [rows (vec (for [[x u] (:outputs a) [y v] (:outputs b)
                        :when (and (or (not= l r) (= x y))
                                   (or (empty? u) (empty? v) (not= (ffirst u) (ffirst v)) (= u v)))]
                    {:left [l x] :right [r y] :to [id (evaluate op x y)] :decision (merge u v)}))]
    {:outputs (vec (distinct (for [{[_ result] :to d :decision} rows]
                               [result (if (= 1 (count d)) d {})])))
     :layers (into [rows] (concat (:layers a) (when (not= l r) (:layers b))))}))
(defn model [lib cur]
  (let [state (get-in cur path) w (get-in state [:situation :world])
        n (world/network w) apps (app/application-topologies n)
        producers (group-by :result-id apps)
        registry (into {} (for [op (conj (keys operations) 'require)]
                            [(session/binding-cell lib op) op]))
        goals (filter #(and (= 'require (registry (:operator-id %)))
                            (= (get-in state [:test :goal])
                               (:goal (:value (world/observe w (:result-id %)))))) apps)
        goal (first (:argument-ids (first goals)))
        domain (into {} (map (juxt :cell :values) (:choices state)))
        budget (volatile! 4096)
        evidence (volatile! #{})]
    (guard (and (= 1 (count goals)) goal (= #{:goal :event} (disj (set (keys (:test state))) :first-answer))
                (empty? (get-in state [:knowledge :entries]))) :goal)
    (letfn [(visit [id ancestors]
              (guard (and (< (count ancestors) 16) (not (ancestors id))) :cycle)
              (cond
                (domain id)
                (do (guard (and (every? small? (domain id)) (:open? (world/observe w id))) :domain)
                    (leaf id (domain id)))
                (seq (producers id))
                (let [[{:keys [operator-id argument-ids]} & more] (producers id)
                      op (registry operator-id) [l r] argument-ids]
                  (guard (and (not more) (operations op) (= 2 (count argument-ids))) :opaque)
                  (let [next-path (conj ancestors id) left (visit l next-path)]
                    (combine budget id op argument-ids left (if (= l r) left (visit r next-path)))))
                :else
                (let [o (world/observe w id)]
                  (guard (and (= :ready (:status o)) (small? (:value o))) :unbound)
                  (vswap! evidence into (:evidence o))
                  {:outputs [[(:value o) {}]] :layers []})))]
      (let [result (visit goal #{})]
        (guard (and (every? (comp boolean? first) (:outputs result))
                    (world/current-evidence? n @evidence)) :invalid)
        {:goal [goal true] :layers (:layers result) :context @evidence}))))

(defn derive-rules [lib regress cur mode]
  (try
    (let [{:keys [context] :as facts} (model lib cur)
          rows (regress (dissoc facts :context))
          singles (set (filter #(= 1 (count %)) rows))
          pairs (when (= mode :pairs)
                  (filter #(and (= 2 (count %)) (not-any? (fn [entry] (singles (conj {} entry))) %)) rows))]
      {:entries (zipmap (concat singles pairs) (repeat context)) :rows (reduce + (map count (:layers facts)))})
    (catch clojure.lang.ExceptionInfo e
      (if-let [why (::reason (ex-data e))] {:fallback why} (throw e)))))
(defn prepare-numeric [lib]
  (search/prepare-query
   (search/open-flow lib (slurp (io/file (.getParentFile (io/file *file*)) "ddb-numeric.lain"))) :next))
(def harness (load-file (str (io/file (.getParentFile (io/file *file*)) "ddb-search-tools.clj"))))

(defn check [lib regress label src expected]
  (let [c (search/cursor lib src)
        cur (if (= label :first) (assoc-in c (into path [:test :first-answer]) true) c)
        [gold trace] ((:trace harness) cur nil)
        make-rules #(derive-rules lib regress cur %)]
    (prn :question label :stock (select-keys gold [:status :tells :recoveries]) :answers (count (:answers gold)))
    (assert (= expected (:answers gold)))
    (doseq [mode [:singles :pairs]]
      (let [{:keys [entries fallback rows]} (make-rules mode)
            [out actual] ((:trace harness) cur entries)]
        (prn mode :rules (count entries) :rows rows :fallback fallback (select-keys out [:status :tells :pruned :recoveries]))
        (assert (= (select-keys gold [:status :answers]) (select-keys out [:status :answers])))
        (assert (cases/sound? (assoc out :knowledge entries) expected))
        (assert (cases/sound? out expected))
        (assert (= actual (select-keys trace (keys actual))))
        (if (= label :opaque)
          (assert (and (= :opaque fallback) (= gold out) (= trace actual)))
          (assert (not fallback)))))
    ;; Only replay on the same immutable question. These are native
    ;; contradiction proofs, irrespective of how a closure computes.
    (when (= label :opaque)
      (let [[again frames] ((:trace harness) cur (:knowledge gold))]
        (assert (= (:answers gold) (:answers again)))
        (assert (= (:status gold) (:status again)))
        (assert (= frames (select-keys trace (keys frames))))
        (assert (< (:tells again) (:tells gold)))
        (prn :learned-replay (select-keys again [:answers :tells :pruned]))))
    (when (and (not= label :opaque) (not= "verify" (first *command-line-args*)))
      ((:benchmark harness) #(:entries (make-rules %)) cur gold))))
(def four "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))")
(def opaque "(let-cell [x] (domain x (list 1 2)) (require (= ((network [y] (+ y 1)) x) 2)) (solve ddb x))")
(defn run-numeric [lib regress]
  (check lib regress :four four [[4]])
  (doseq [f cases/cases]
    (check lib regress (:case f) (cases/source f) (cases/oracle f)))
  (check lib regress :opaque opaque [[1]]))

;; World search uses actual values. AMB uses indices into each choice's
;; declared domain. Reject any untranslatable literals.
(defn amb-table [choices entries]
  (let [domains (into {} (map (juxt :cell :values) choices))
        literal (fn [[source x]]
                  (let [index (.indexOf ^java.util.List (domains source) x)]
                    (assert (nat-int? index)) [source index]))]
    (contracts/checked ::contracts/knowledge
                       (into #{} (for [[row context] entries]
                                   {:literals (into #{} (map literal) row) :context context})))))
(defn amb-repair [choices knowledge context]
  (let [records (mapv #(contracts/initial-choice (:cell %) (:values %)) choices)
        known (learning/closure knowledge records)]
    (loop [rs records prev nil actions []]
      (assert (< (count actions) 32))
      (let [request (policy/decide rs known prev context)
            action (:action request)]
        (if (#{:withdraw :choose} action)
          (recur (mapv #(policy/advance-choice % request) rs) request (conj actions action))
          [action (mapv #(nth (:domain %) (:index %)) rs) actions])))))

(defn check-amb [lib regress]
  (let [f (first cases/cases) cur (search/cursor lib (cases/source f))
        choices (get-in cur (conj path :choices))
        entries (:entries (derive-rules lib regress cur :pairs))
        knowledge (amb-table choices entries)
        [status answer actions] (amb-repair choices knowledge #{})
        expected (set (cases/oracle f))]
    (assert (and (= status :idle) (expected answer)))
    (doseq [a (cases/domain f) b (cases/domain f) c (cases/domain f)]
      (let [tuple [a b c]
            assignment (into #{} (map (fn [choice x] [(:cell choice) (.indexOf ^java.util.List (:values choice) x)]) choices tuple))]
        (assert (= (not (expected tuple)) (learning/blocked? knowledge assignment #{})))))
    (prn :amb :answer answer :actions actions :checked 125)))

(defn check-premises [regress]
  (let [limit (ids/new-node-id)
        lib (search/prepare {'limit limit})
        question "(let-cell [x] (domain x (list 1 2)) (require (= x limit)) (solve ddb x))"
        revise (fn [s [epoch status x]]
                 (let [ctx #{{:source limit :timestamp epoch :premises-status status}}
                       update (collection/content {:base x :support ctx :premise-state ctx})]
                   (:session (session/advance s [(session/cell-input limit update)]))))
        [one off restored changed] (rest (reductions revise lib [[1 :active 2] [2 :retracted 2] [3 :active 2] [4 :active 1]]))
        old (search/cursor one question)
        state (get-in old path)
        entries (:entries (derive-rules one regress old :pairs))
        context (first (vals entries))
        knowledge (amb-table (:choices state) entries)
        old-table (assoc (:knowledge state) :entries entries)
        blocked (first (keys entries))]
    (assert (= #{{:source limit :timestamp 1 :premises-status :active}} context))
    (assert (proof/match old-table (:situation state) blocked))
    (assert (= [2] (second (amb-repair (:choices state) knowledge context))))
    (doseq [[s epoch expected] [[one 1 [[2]]] [off 2 nil] [restored 3 [[2]]] [changed 4 [[1]]]]]
      (let [cur (if (= epoch 1) old (search/cursor s question))
            situation (get-in cur (conj path :situation))
            n (world/network (:world situation))
            {:keys [entries fallback]} (derive-rules s regress cur :pairs)
            current? (world/current-evidence? n context)
            live (:versions (world/observe (:world situation) limit))
            stale-match (proof/match old-table situation blocked)]
        (assert (= (= 1 epoch) current? (boolean stale-match)))
        (assert (= current? (learning/blocked? knowledge (contracts/assignment
                                                          (mapv #(contracts/initial-choice (:cell %) (:values %)) (:choices state))) live)))
        (when-not current? (assert (= [1] (second (amb-repair (:choices state) knowledge live)))))
        (if expected
          (do (assert (= #{{:source limit :timestamp epoch :premises-status :active}} (first (vals entries))))
              (doseq [table [nil entries]]
                (assert (= expected (:answers (first ((:trace harness) cur table)))))))
          (assert (and fallback (empty? entries))))
        (prn :limit epoch :old-rule-valid current? :fallback fallback :answers expected)))))

(defn check-repair [lib regress]
  (let [run (load-file (str (io/file (.getParentFile (io/file *file*)) "ddb-amb.clj")))]
    (doseq [fixture cases/cases]
      (let [cur (search/cursor lib (cases/source fixture))
            choices (get-in cur (conj path :choices))
            entries (:entries (derive-rules lib regress cur :pairs))]
        (run fixture choices (amb-table choices entries))))))

;; The domain contains only tagged values already present in the input.
;; A stage distinguishes the uses of a decision in different applications.
(def demand-rules [{:head [:wanted [:t]] :body [[:seed [:t]]]}
                   {:head [:wanted [:i]] :body [[:edge [:o :i]] [:wanted [:o]]]}
                   {:head [:supported [:stage :d]] :body [[:row [:o :stage :d]] [:wanted [:o]]]}])
(defn check-datalog [lib regress]
  (doseq [f cases/cases]
    (let [cur (search/cursor lib (cases/source f))
          {:keys [goal layers]} (model lib cur)
          rows (into #{} (mapcat (fn [[i xs]] (map (fn [x] [(:to x) i (:decision x)]) xs)) (map-indexed vector layers)))
          edges (set (for [r (mapcat identity layers) k [:left :right]] [(:to r) (k r)]))
          answer (logic/run {:seed #{[goal]} :edge edges :row rows} demand-rules)
          live (:supported answer)
          ;; Complement only after the positive least fixed point completes.
          missing (set (for [[_ i d] rows :when (and (seq d) (not (contains? live [i d])))] d))
          minimal (set (remove (fn [d] (and (= 2 (count d)) (some #(missing (conj {} %)) d))) missing))
          prior (:entries (derive-rules lib regress cur :pairs))]
      (assert (some? prior))
      (assert (= minimal (set (keys prior))))
      (assert (cases/sound? {:outputs (get-in cur (conj path :outputs)) :knowledge (zipmap minimal (repeat #{}))} (cases/oracle f)))
      (prn (:case f) :matches true :blocked (count minimal) :wanted (count (:wanted answer))))))

(if (= "library" (first *command-line-args*))
  {:derive derive-rules :prepare prepare-numeric :four four :opaque opaque :tools harness}
  (try
    (let [lib (search/prepare) regress (prepare-numeric lib)]
      (if (= "first" (second *command-line-args*))
        (check lib regress :first (cases/source (first cases/cases)) [[3 4 5]])
        (case (first *command-line-args*)
          ("upstream" "upstream-worker")
          ((load-file (str (io/file (.getParentFile (io/file *file*)) "ddb-upstream.clj")))
           lib model demand-rules (first *command-line-args*) *file*
           {:trace (:trace harness) :amb-table amb-table})
          "premises" (do (check-premises regress) (check-amb lib regress))
          "datalog" (check-datalog lib regress)
          "repair" (check-repair lib regress)
          (run-numeric lib regress))))
    (finally (shutdown-agents))))
