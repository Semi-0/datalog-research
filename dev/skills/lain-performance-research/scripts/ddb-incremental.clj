;; Compare the actual live dispatch with replay from the same open question.
(require '[clojure.java.io :as io] '[clojure.string :as str]
         '[search.model :as model] '[search.adapter :as search] '[search.stream :as stream]
         '[propagators.experimental.amb.observation :as obs]
         '[propagators.compiler-2.session :as session] '[world.primitives :as world])

;; Loaded by ddb-default after its ddb-resume component.
(declare inc-ready resume importable appended local-value?)

(defn question [header src]
  {:header header :offers (model/implementations src)})

(defn family [args options]
  (question (str "(ddb:open f) (define inc5 (network [n] (+ n 5)))"
                 "(define result (f " args ")) (<-> result 15) (ddb:solve-all result)")
            (apply str (for [[label body] options]
                         (str "(define f ((hypo-net '" label ") [x" (when (= args "5 10") " y") "] " body "))")))))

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
     :mixed-live (family "5" [["bad" "(if (< x 9) (* x 2) x)"]
                              ["shared" "(+ (inc5 x) 5)"]
                              ["nested" "((network [v] (+ v 10)) x)"]
                              ["list" "(car (list (+ x 10)))"]
                              ["wire" "(let-cell [out] (<-> (+ x 10) out) out)"]
                              ["slot" "(let-cell [obj spare] (p:slot 'fun (network [u] (+ u 10)) obj) (p:slot 'spare spare obj) ((p:slot 'fun obj) x))"]])
     :multi (family "5 10" [["bad" "(- x y)"] ["sum" "(+ x y)"] ["also" "(if (< x y) (+ y x) x)"]])
     :first (question chain source)
     :chain (question all (str source extra))
     :hidden (question all (str (str/replace source "(+ x 1)" "(+ (+ x 1) 0)") extra))
     :independent (question independent (str left right))
     :earlier (question independent (str left right "(define f ((hypo-net 'triple) [x] (* x 3)))")))))

(defn inspect-domains [m w]
  (doseq [family (:choices m)]
    (let [port (get-in m [:ports (get-in m [:options family])])
          labels (mapv second (get-in m [:labels family]))
          view (obs/list-snapshot (world/network w) port)]
      (assert (and (:ready? view) (= labels (:items view)))))))

(defn stream-trial [{:keys [env solve-fn route-fn inspect]} spec arm]
  (let [lib (:lib env)
        run (resume lib #(route-fn env nil %) solve-fn arm)]
    (loop [m (model/watch lib (:header spec)) xs (:offers spec) trace []]
      (if-let [form (first xs)]
        (let [m (model/offer m form)
              cur (model/snapshot m)
              out (if inspect
                    (let [observer search/*event*]
                      (inspect-domains m (get-in cur (into inc-ready [:situation :world])))
                      (binding [search/*event* (fn [id state]
                                                 (when (= id inspect)
                                                   (inspect-domains m (get-in state [:situation :world])))
                                                 (observer id state))]
                        (run cur)))
                    (run cur))
              _ (model/publish m cur out)
              row (merge (select-keys out [:answers :status :tells :recoveries :pruned]) (meta out))
              rows (conj trace row)]
          (if (= :satisfied (:status out)) rows (recur m (next xs) rows)))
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
        trace (stream-trial (assoc job :solve-fn observed :inspect id) spec arm)]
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

(defn check-streams [{:keys [env solve-fn route-fn]}]
  (let [lib (:lib env)
        fresh #(solve-fn (route-fn env nil %))
        solver #(resume lib (partial route-fn env nil) solve-fn :reuse)
        solve (solver)
        src "(ddb:open f) (define result (f 5)) (<-> result 15) (define report (ddb:solve-all result))"
        root (model/watch lib src)
        [a b c d] (model/implementations
                   "(define f ((hypo-net 'bad) [x] x))
                    (define f ((hypo-net 'ten) [x] (+ x 10)))
                    (define f ((hypo-net 'triple) [x] (* x 3)))
                    (define f ((hypo-net 'late) [x] (missing x)))")
        branch #(model/snapshot (reduce model/offer root %))
        check (fn [cur slice]
                (let [got (solve cur)
                      fields [:status :answers]]
                  (assert (= slice (:slice (meta got))))
                  (assert (= (select-keys (fresh cur) fields) (select-keys got fields)))
                  got))]
    (assert (nil? (appended [['a]] [['b 'a]])))
    (assert (nil? (appended [['a] ['b]] [['a 'c] ['b 'd]])))
    (assert (not (local-value? '#{x} '(cell:reference x))))
    (assert (not (local-value? '#{x} '(console:out x))))
    (check (branch [a]) nil)
    (check (branch [a b]) 0)
    ;; Same frame and labels, different first body in an immutable sibling.
    (let [other (first (model/implementations "(define f ((hypo-net 'bad) [x] (+ x 10)))"))]
      (assert (= '[[bad] [ten] [triple]] (:answers (check (branch [other b c]) nil)))))
    (assert (= :pending (:status (check (branch [a b c d]) nil))))
    (check (branch [a b]) nil)
    (assert (= :completed (:status (check (model/snapshot (model/close (reduce model/offer root [a b c]) 'result)) nil))))
    (let [run (fn [f text]
                (with-open [r (io/reader (java.io.StringReader. text))]
                  (with-out-str (stream/run lib r f))))
          chain (slurp (io/resource "examples/open.lain"))
          offers (str/join "\n" (map pr-str [a b c]))]
      (doseq [text [chain (str/replace chain "console:out result" "console:out b")
                    (str src " (console:out (p:slot 'answers report)) " offers " (ddb:close result)")
                    (str src " (console:out (p:slot 'tells report)) " offers " (ddb:close result)")
                    (str src " " (pr-str a) " (ddb:close result)")]]
        (assert (= (run fresh text) (run (solver) text)))))))

(defn measure-streams [env route-fn tools [order n only]]
  (let [job {:env env :solve-fn (:solve tools) :route-fn route-fn}
        arms [:fresh :delta :reuse]
        trials (if (= "verify" order) 0 (parse-long (or n "5")))
        cases (filter #(or (nil? only) (= only (name (first %)))) (workloads))]
    (assert (and (#{"normal" "reverse" "verify"} order) (seq cases)
                 (or (= "verify" order) (pos-int? trials))))
    (when (zero? trials) (check-exhaustion job) (check-streams job))
    (doseq [[k spec] cases]
      (when (zero? trials) (assert (apply = (map #(inspect-trial job spec %) arms)) k))
      (let [run #(stream-trial job spec %)
            control (zipmap arms (map run arms))
            observations (fn [a] (mapv #(select-keys % [:answers :status]) (control a)))]
        (assert (apply = (map observations arms)) [k control])
        (let [oracle (case k
                       :mixed-live '[[shared] [nested] [list] [wire] [slot]]
                       :multi '[[sum] [also]]
                       :first '[[plus-ten triple minus-three]]
                       (:chain :hidden) '[[plus-ten double plus-twelve] [plus-ten triple minus-three]]
                       :independent '[[ten ten] [ten triple]]
                       :earlier '[[ten ten] [ten triple] [triple ten] [triple triple]])]
          (assert (= oracle (:answers (peek (:fresh control)))))
          (assert (some :slice (:reuse control)))
          (assert (= (case k :independent 8 :earlier 10 0) (:hits (aggregate (:reuse control))))))
        (doseq [arm arms] (prn :case k arm (aggregate (control arm))))
        (prn :trace k (mapv (fn [row] (mapv row [:tells :recoveries :hits :bank :slice])) (:reuse control)))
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
