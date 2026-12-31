;; Isolated experiment. Never attach these Var hooks to an interactive session.
;; Reify a closure's emitted declaration facts once. Replay with a private
;; address array and recheck all recorded library symbol uses in the live root.
(require '[search.adapter :as s] '[propagators.compiler-2.runtime.application :as app]
         '[propagators.compiler-2.model.env :as env]
         '[propagators.compiler-2.model.context :as context]
         '[propagators.compiler-2.model.operator-value :as op]
         '[propagators.compiler-2.session :as session]
         '[propagators.network :as n] '[propagators.cells.cell :as c]
         '[propagators.ids :as ids] '[propagators.gur :as gur] '[propagators.compiler-2.model.env.index :as idx]
         '[propagators.datastructures.compound-object.network-slot :as slot]
         '[propagators.message :as msg] '[propagators.stdlib.observation :as obs]
         '[propagators.propagator :as prop] '[world.primitives :as world])
(def library (s/prepare))
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn catalog []
  (let [network (session/network (world/start library))
        owners (into {} (for [[id v] (:env network) :when (c/cell? v)
                              :let [f (c/cell-strongest v)] :when (app/compiler-callable? f)]
                          [(app/declaration-id-key f) (app/callable-declaration f)]))]
    [network owners]))
(def loaded (catalog))
(def base (first loaded))
(def owners (second loaded))

(def original @#'app/declare-closure-effects)
(def ^:dynamic *recording* false)
(defn reject [reason] (throw (ex-info "Unsupported fact" {:reason reason})))
(defn capture [args]
  ;; Record ordering even for IDs consumed by temporary compiler work.
  (let [tape (volatile! []) lookups (volatile! {})
        new-id ids/new-node-id derive ids/derived-id make-context context/context-value
        lookup env/lexical-binding-status
        r (with-redefs [ids/new-node-id (fn [] (let [x (new-id)] (when *recording* (vswap! tape conj [:new x])) x))
                        ids/derived-id (fn [k] (let [x (derive k)] (when *recording* (vswap! tape conj [:derived x k])) x))
                        context/context-value (fn [f a o] (let [x (binding [*recording* false] (make-context f a o))]
                                                            (vswap! tape conj [:context x [f a o]]) x))
                        env/lexical-binding-status (fn [net sym frame]
                                                     (let [r (lookup net sym frame)]
                                                       (when-let [id (:binding/id r)]
                                                         (when (contains? (:env base) id) (vswap! lookups assoc sym id))) r))]
            (binding [*recording* true] (apply original args)))]
    [r @tape @lookups]))
;; A port refers to a slot in this invocation, never an old application ID.
(defrecord Port [index])
(defn read-port [^objects table ^Port p] (aget table (int (:index p))))
(defn build [x table] (cond (instance? Port x) (read-port table x)
                            (fn? x) (x table)
                            :else x))
(defn vec-factory [xs]
  (let [[a b c d] xs]
    (case (count xs)
      0 []
      1 (fn [t] [(build a t)])
      2 (fn [t] [(build a t) (build b t)])
      3 (fn [t] [(build a t) (build b t) (build c t)])
      4 (fn [t] [(build a t) (build b t) (build c t) (build d t)])
      (fn [t] (mapv #(build % t) xs)))))
(defn template [refs x]
  (cond
    (ids/node-id? x) (or (get refs x) (when (contains? (:env base) x) x) (reject :foreign))
    (and (set? x) (every? symbol? x)) x
    (vector? x) (vec-factory (mapv #(template refs %) x))
    (seq? x) (let [v (vec-factory (mapv #(template refs %) x))] (fn [t] (seq (build v t))))
    (map? x) (if (record? x) (reject :opaque)
                 (let [items (mapv (fn [[k v]] [(template refs k) (template refs v)]) x)]
                   (fn [t] (reduce (fn [m [k v]] (assoc m (build k t) (build v t))) {} items))))
    (or (boolean? x) (keyword? x) (number? x) (symbol? x) (string? x) (nil? x)) x
    :else (reject :opaque-value)))
(defn projection [inputs outputs net]
  (let [v (n/network-cell-strongest net (first inputs))]
    (if (prop/concrete-inputs? net inputs)
      [(msg/message (first outputs) (op/operator-declaration v))] [])))
(defn recipe [ref apps {:keys [op id scope name inputs outputs]}]
  (let [i (ref id) label (ref name)]
    (case op
      :network/declare-cell (if name (fn [t] (gur/declare-cell (build i t) (build label t)))
                                (fn [t] (gur/declare-cell (build i t))))
      :network/bind-name (let [s (ref scope)] (fn [t] (gur/bind-name (build s t) (build label t) (build i t))))
      :network/declare-propagator
      (if (= :propagator/anonymous name)
        (let [[_ f ports out] (or (apps id) (reject :apply))
              a (ref f) b (ref ports) c (ref out)]
          (fn [t] (gur/apply-closure-effect (build a t) (build b t) (build c t))))
        (let [a (ref inputs) b (ref outputs) kind (first name)]
          (when-not (#{:compiler-2/definition :compiler-2/application :compiler-2/operator-declaration :compound-object/network-slot} kind) (reject :prop))
          (fn [t] (let [x (build a t) y (build b t) nm (build label t)]
                    (gur/declare-prop (build i t) nm x y
                                      (case kind
                                        :compound-object/network-slot (slot/network-slot-activation (second nm) (first x) (second x))
                                        :compiler-2/operator-declaration projection
                                        obs/activation)))))))))
(defn ports [ctx args out] (into [(:closure-id ctx) out] args))
;; Reconstruct only known declarations. An unsupported body stays on the compiler.
(defn describe [[compiler d lex info ctx args out mode] [r tape lookups]]
  (let [init (ports ctx args out)
        _ (when-not (apply distinct? init) (reject :aliased))
        refs (volatile! (zipmap init (map ->Port (range))))
        ctxs (java.util.IdentityHashMap.)
        ref #(template @refs %)
        apps (into {} (for [[kind id k] tape :when (and (= kind :derived) (= :apply-prop (last k)) (= :gur.flat (first k)))] [id (second k)]))
        steps (mapv (fn [j [kind id k]]
                      (let [p (->Port (+ (count init) j))
                            op (case kind
                                 :new (fn [_] (ids/new-node-id))
                                 :derived (let [x (ref k)] (fn [t] (ids/derived-id (build x t))))
                                 :context (let [[frame app ast] k f (ref frame) a (ref app)]
                                            (fn [t] (context/context-value (build f t) (build a t) ast))))]
                        (if (= :context kind) (.put ctxs id p) (vswap! refs assoc id p)) op))
                    (range) tape)
        projs (into {} (for [e (:effects r) :when (and (= :network/declare-propagator (:op e)) (vector? (:name e))
                                                       (= :compiler-2/operator-declaration (first (:name e))))]
                         [(first (:outputs e)) (first (:inputs e))]))
        effects (mapv #(recipe ref apps %) (:effects r))
        messages (mapv (fn [{:keys [id value]}]
                         (let [i (ref id)
                               value-ref (or (.get ctxs value)
                                             (when-let [source (projs id)]
                                               (when (and (contains? (:env base) source)
                                                          (identical? value (op/operator-declaration (n/network-cell-strongest base source))))
                                                 (fn [t] (op/operator-declaration (n/network-cell-strongest (aget ^objects t (dec (alength ^objects t))) source)))))
                                             (ref value))]
                           (fn [t] (msg/message (build i t) (build value-ref t))))) (:messages r))]
    {:lex lex :lookups lookups :mode mode :compiler compiler :arity (count init)
     :run (fn [net values]
            (let [offset (count values) end (+ offset (count steps)) t (object-array (inc end))]
              (aset t end net)
              (dotimes [j offset] (aset t j (values j)))
              (dotimes [j (count steps)] (aset t (+ j offset) ((steps j) t)))
              {:effects (mapv #(% t) effects) :messages (mapv #(% t) messages)}))}))
(defn valid? [plan net lex compiler mode params]
  (and (:run plan) (identical? compiler (:compiler plan)) (= mode (:mode plan)) (= lex (:lex plan))
       (= (count params) (:arity plan)) (apply distinct? params)
       (every? (fn [[sym id]] (and (= id (env/lexical-binding-id net sym lex))
                                   (identical? (n/network-cell-strongest net id) (n/network-cell-strongest base id)))) (:lookups plan))))
(defn wrap [bank counters]
  (fn [compiler d lex info ctx args out mode]
    (let [plan (get @bank d) net (:network ctx) values (ports ctx args out)]
      (cond
        (or (nil? (owners d)) (not (identical? info (owners d))))
        (do (vswap! counters update :local (fnil inc 0)) (original compiler d lex info ctx args out mode))
        (nil? plan)
        (let [params [compiler d lex info ctx args out mode] [r :as snapshot] (capture params)
              recipe (try (let [candidate (describe params snapshot)]
                            (if (valid? candidate net lex compiler mode values) candidate {:reject :uncertain}))
                          (catch clojure.lang.ExceptionInfo e (if-let [reason (:reason (ex-data e))] {:reject reason} (throw e))))]
          (vswap! bank assoc d recipe) r)
        (valid? plan net lex compiler mode values)
        (do (vswap! counters update :hit (fnil inc 0)) ((:run plan) net values))
        :else (do (vswap! counters update (or (:reject plan) :guard) (fnil inc 0))
                  (original compiler d lex info ctx args out mode))))))
(defn question [target] (s/cursor library (str "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x " target ")) (solve ddb x))")))
(defn finish [cur]
  (loop [c cur i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i 2000)) (recur (s/step c) (inc i))) [i (:machine c)])))
(require '[tests.ddb-test :as d] '[benchmarks.cases :as cases] '[clojure.java.io :as io] '[propagators.network-builder :as nb] '[propagators.semantic-trace.facts :as trace])
(defn checked-run [cur emit]
  (let [plans (volatile! []) make @#'s/application]
    (with-redefs [ids/new-node-id emit
                  s/application (fn [n f] (let [r (make n f)] (vswap! plans conj r) r))]
      [(@#'d/finish-cursor cur) @plans])))
(defn entries [net]
  (update-vals (:env net) #(if (prop/prop? %) [:prop (:name %)] [:cell (c/cell-name %)])))
(defn inspect [cur bank oracle]
  (let [sentinel (ids/new-node-id) cur (update cur :network nb/install-cell sentinel 73 73)
        active (volatile! {}) fresh ids/new-node-id raw (java.util.ArrayList.)
        [ref ps] (checked-run cur #(let [x (fresh)] (.add raw x) x))
        it (.iterator raw)
        [r qs] (with-redefs [app/declare-closure-effects (wrap bank active)]
                 (checked-run cur #(.next it)))]
    (prn :events (count (second ref)) :matches (= ref r) :plans (count qs) :ids (.size raw) :calls @active)
    (assert (pos? (get @active :hit 0)))
    (assert (not (.hasNext it)))
    (assert (= ref r))
    (assert (= oracle (set (get-in ref [0 :done :answers]))))
    (assert (= (count ps) (count qs)))
    (doseq [[p q] (map vector ps qs)]
      (let [a (:network p) b (:network q)]
        (assert (= 73 (n/network-cell-strongest b sentinel)))
        (assert (= (dissoc p :network) (dissoc q :network)))
        (doseq [f [:graph :relationship :dict entries #(trace/applications % [:outer]) #(trace/copies % [:outer])]]
          (let [x (f a) y (f b)]
            (when-not (= x y)
              (prn :diff f :plan (.indexOf ps p) (take 5 (when (map? x) (remove #(= (get x %) (get y %)) (keys x)))))
              (throw (ex-info "Topology differs" {})))))))
    (prn :passed (count ps))
    (set (mapcat (juxt :in :out) qs))))
(def questions (concat (for [c cases/cases] [(:case c) (cases/source c) (set (cases/oracle c))])
                       [[:chain (slurp (io/resource "examples/hypotheses.lain")) '#{[plus-ten triple minus-four]}]
                        [:skip "(ddb:solve '[(define a ((hypo-net 'one) [x] (+ x 1))) (define a ((hypo-net 'two) [x] (+ x 2))) (define unused ((hypo-net 'red) [x] x)) (define unused ((hypo-net 'blue) [x] x)) (require (= (a 0) 2))])" '#{[two red] [two blue]}]]))

(defn check-change [store]
  ;; Add a nearer binding for the same operator. Even if its current value
  ;; is identical, the old wiring would be wrong on the next write.
  (let [cur (question 4)
        [frame sym id] (first (for [plan (vals @store) [sym id] (:lookups plan)
                                    :when (= sym 'data:get)] [(:lex plan) sym id]))
        fresh (ids/new-node-id)
        value (n/network-cell-strongest (:network cur) id)
        child (update cur :network #(-> % (nb/install-cell fresh value value)
                                        (idx/declare-binding-address frame sym fresh)))
        active (volatile! {})]
    (assert (= id (env/lexical-binding-id (:network cur) sym frame)))
    (assert (= fresh (env/lexical-binding-id (:network child) sym frame)))
    (assert (= (finish child)
               (with-redefs [app/declare-closure-effects (wrap store active)] (finish child))))
    (assert (pos? (get @active :guard 0)))
    (prn :rebound sym :counts @active)))
(require '[propagators.compiler-2.main :as m] '[propagators.compiler-2-application-runtime-test :as at]
         '[propagators.cells.value :as value])
(defn arithmetic []
  (doseq [[source expected] [["(network [x] (+ x 1))" [4 6]] ["(network [x] (+ x x))" [6 10]]]]
    (let [state (m/compile-source source)
          root (nb/run-propagators (:net state) (:props state))
          f (n/network-cell-strongest root (:cell state))
          bank (volatile! {}) calls (volatile! {}) install @#'s/application
          _ (assert (app/compiler-callable? f))
          [a b] (with-redefs [base root owners {(app/declaration-id-key f) (app/callable-declaration f)}
                              app/declare-closure-effects (wrap bank calls)]
                  (let [a (install root f)]
                    [a (install (:network a) f)]))
          net (:network b)
          frame #(:frame-id (app/application-topology-for-result net (:out %)))
          local #(env/lexical-binding-id net 'x (frame %))
          write @#'at/seed-and-run
          start (write net (:in b) 5)
          both (write start (:in a) 3)
          results #(mapv (fn [x] (n/network-cell-strongest % (:out x))) [a b])]
      (prn :source source :effects @calls :results (results both) :frames (not= (frame a) (frame b)))
      (assert (pos? (get @calls :hit 0)))
      (assert (and (frame a) (frame b) (not= (frame a) (frame b))))
      (assert (and (local a) (local b) (not= (local a) (local b))))
      (assert (= [3 5] (mapv #(n/network-cell-strongest both (local %)) [a b])))
      (assert (= expected (results both)))
      (assert (value/nothing? (first (results start))))
      (assert (every? value/nothing? (results net))))))

(defn verify-replay []
  (arithmetic)
  (let [store (volatile! {})]
    (with-redefs [app/declare-closure-effects (wrap store (volatile! {}))] (finish (question 4)))
    (check-change store)
    (let [sets (mapv #(inspect (question %) store (if (= % 5) #{} #{[%]})) [4 4 3 5])]
      (assert (= (reduce + (map count sets)) (count (apply clojure.set/union sets)))))
    (doseq [[k source oracle] questions]
      (prn :checking k)
      (inspect (s/cursor library source) store oracle))
    (prn :verified :fresh-questions)))
(defn sample [cur bank]
  (let [a (.getCurrentThreadAllocatedBytes clock) b (.getCurrentThreadCpuTime clock) start (System/nanoTime)
        active (volatile! {}) result (if bank (with-redefs [app/declare-closure-effects (wrap bank active)] (finish cur)) (finish cur))
        elapsed (- (System/nanoTime) start)
        cpu (- (.getCurrentThreadCpuTime clock) b) alloc (- (.getCurrentThreadAllocatedBytes clock) a)]
    {:result result :hits (get @active :hit 0) :cpu cpu :elapsed elapsed :bytes alloc}))
(defn med [v] (nth (sort v) (quot (count v) 2)))
(defn bench [k open iterations]
  (let [warm (volatile! {}) _ (sample (open) warm)
        pairs (mapv (fn [i] (let [cur (open) arms {:stock nil :cold (volatile! {}) :warm warm}
                                  keys (case (mod i 3) 0 [:stock :cold :warm] 1 [:cold :warm :stock] [:warm :stock :cold])
                                  batch (into {} (for [j keys] [j (sample cur (arms j))]))]
                              (assert (apply = (map :result (vals batch))))
                              (assert (pos? (get-in batch [:warm :hits])))
                              (update-vals batch #(dissoc % :result)))) (range (+ 5 iterations)))
        rows (drop 5 pairs)]
    (doseq [arm [:stock :cold :warm]]
      (prn :trial k arm :n iterations :medians (mapv (fn [metric] (med (map #(get-in % [arm metric]) rows))) [:hits :bytes :cpu :elapsed])
           :wins (mapv (fn [metric] (count (filter #(< (get-in % [arm metric]) (get-in % [:stock metric])) rows))) [:bytes :cpu]))
      (flush))))

(defn benchmark []
  (let [samples (repeatedly 8 (fn [] (let [a (.getCurrentThreadAllocatedBytes clock) b (.getCurrentThreadCpuTime clock)
                                           [_ current] (catalog)]
                                       (assert (= (count current) (count owners)))
                                       [(- (.getCurrentThreadAllocatedBytes clock) a) (- (.getCurrentThreadCpuTime clock) b)])))
        warmed (drop 3 samples)]
    (prn :catalog :bytes (med (map first warmed)) :cpu-ns (med (map second warmed))))
  (bench :four #(question 4) 15)
  (doseq [[k source _] questions :when (#{:chain :skip :irrelevant :unsatisfiable} k)]
    (bench k #(s/cursor library source) 5)))
;; Creation counts and forced-GC estimates are deliberately outside timing.
(defn installs [cur registry]
  (let [make prop/construct-propagator counters (volatile! {}) calls (volatile! 0)
        observed (with-redefs [prop/construct-propagator
                               (fn [& args]
                                 (let [f (apply make args)]
                                   (if (= 5 (count args))
                                     (fn [net] (let [result (f net)] (vswap! calls inc) result))
                                     f)))
                               app/declare-closure-effects (if registry (wrap registry counters) original)]
                   (finish cur))]
    (assert (= [[4]] (get-in observed [1 :done :answers])))
    (prn :installations (if registry :replay :stock) @calls @counters)))
(def held (atom nil))
(defn live []
  (System/gc)
  (Thread/sleep 120)
  (.getUsed (.getHeapMemoryUsage (java.lang.management.ManagementFactory/getMemoryMXBean))))
(defn registry []
  (let [store (volatile! {}) counters (volatile! {})]
    (with-redefs [app/declare-closure-effects (wrap store counters)]
      (finish (question 4)))
    (assert (pos? (get @counters :hit 0)))
    store))
(defn measure-storage []
  (let [cur (question 4)]
    (installs cur nil)
    (installs cur (registry)))
  (dotimes [_ 5] (registry))
  (doseq [cnt [4 12]]
    (dotimes [_ 2] (live))
    (let [before (live)]
      (reset! held (vec (repeatedly cnt registry)))
      (live)
      (let [during (live)]
        (reset! held nil)
        (live)
        (prn :banks cnt :retained-per-bank (quot (- during before) cnt)
             :drift-per-bank (quot (- (live) before) cnt))))))

;; One bank per batch. Count both catalog construction and first recording.
(defn batch [cursors shared?]
  (let [a (.getCurrentThreadAllocatedBytes clock) b (.getCurrentThreadCpuTime clock)
        store (when shared? (volatile! {}))
        run (fn []
              (mapv (fn [cur]
                      (let [r (sample cur store)]
                        [(- (.getCurrentThreadAllocatedBytes clock) a)
                         (- (.getCurrentThreadCpuTime clock) b)
                         (:result r) (:hits r)])) cursors))]
    (if shared?
      (let [[network descriptions] (catalog)]
        (with-redefs [base network owners descriptions] (run)))
      (run))))
(defn amortize []
  (let [series
        (mapv (fn [i]
                (let [cursors (mapv question [4 3 2 4 3])
                      [first-run second-run] [(batch cursors (odd? i)) (batch cursors (even? i))]
                      [stock shared] (if (odd? i) [second-run first-run] [first-run second-run])]
                  (mapv (fn [[a b x] [c d y hits]]
                          (assert (= x y))
                          (assert (pos? hits))
                          [a c b d]) stock shared))) (range 12))
        pairs (drop 4 series)]
    (doseq [i (range 5)]
      (prn :batch (inc i) :medians (mapv (fn [j] (med (map #(get-in % [i j]) pairs))) (range 4))
           :wins (mapv (fn [j] (count (filter #(< (get-in % [i (inc j)]) (get-in % [i j])) pairs))) [0 2])))))

(try
  (case (first *command-line-args*)
    "check" (verify-replay)
    "bench" (do (benchmark) (amortize) (measure-storage))
    "heap" (measure-storage)
    "batch" (amortize)
    nil (do (verify-replay) (benchmark) (amortize) (measure-storage)))
  (finally (shutdown-agents)))
