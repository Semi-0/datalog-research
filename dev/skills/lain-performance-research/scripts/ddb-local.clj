;; Experimental live adapter. Loaded only by ddb-default.clj local.
(require '[search.model :as model] '[world.primitives :as world] '[search.stream :as stream]
         '[clojure.java.io :as io] '[clojure.string :as str] '[propagators.compiler-2.session :as session])
(declare resume ready route tools sibling operation small?)

(def local-file (sibling "ddb-local.lain"))
(defn local-lib [env]
  (let [lib (world/source (:lib env) "local-choices" (slurp local-file))]
    (assoc env :lib lib :local (session/binding-value lib 'local:choose))))

(def adaptive-file (sibling "ddb-adaptive.lain"))
(defn adaptive-lib [env]
  (let [lib (world/source (:lib env) "adaptive" (slurp adaptive-file))]
    (assoc env :lib lib :gate (session/binding-value lib 'adaptive:gate)
           :offset (session/binding-value lib 'adaptive:offset))))

(defn local-text [forms] (str/join "\n" (map pr-str forms)))

(defn local-header [lib forms arm]
  (let [choosers (filter #(= 'choose (first %)) forms)
        names (mapv second choosers)
        defs (filter #(= 'define (first %)) forms)
        wires (filter #(#{'constraint:+ '<->} (first %)) forms)
        [op left right total :as wire] (first wires)
        numeric (= op 'constraint:+)
        result (if numeric 'result left)
        call (some #(when (= result (second %)) (nth % 2)) defs)
        last-input (when (and (seq? call) (= (last names) (first call))
                              (= 2 (count call)) (symbol? (second call))) (second call))
        inverse? (or (and (= arm :local) (or numeric last-input))
                     (and (= arm :adaptive) numeric))
        ;; Each number has its own inverse demand. Only the second choice
        ;; can see a settled demand under this ordering.
        other (gensym "other")
        opposite (if (= (last names) left) right left)
        demand (gensym "wanted")
        question (concat [(cons 'ddb:open names)] defs
                         (when numeric [(list 'define result (list '+ left right))])
                         (when inverse?
                           (cond-> [(list 'define demand (list '- result (if numeric opposite last-input)))]
                             numeric (conj (list 'define other (list '- result (last names))))))
                         [(if numeric (list '<-> result total) wire)
                          (list 'ddb:solve result)])
        m (do
            (when-not (and (seq names) (= 1 (count wires))
                           (not-any? '#{+ - *} (concat names (map second defs)))
                           (= (count forms) (+ (count names) (count defs) 1))
                           (every? #(and (= 2 (count %)) (symbol? (second %))) choosers)
                           (if numeric
                             (and (= 4 (count wire)) (= 2 (count names)) (empty? defs)
                                  (= (set names) #{left right}) (small? total))
                             (and (= 3 (count wire)) (symbol? left) (small? right))))
              (throw (ex-info "Expected local choices and one named wire or sum" {})))
            (model/watch lib (local-text question)))]
    (cond-> (assoc m :numeric? numeric :demand (when inverse? (get-in m [:ports demand])))
      (and (= arm :adaptive) last-input (not numeric))
      (assoc :inverse-input (get-in m [:ports last-input]))
      numeric
      (update :session session/extend-session
              (session/session-extension
               {:id "number-ports" :target (:frame m)
                :files {"number-ports" (local-text (for [n names] (list '-> (get-in m [:selectors n]) n)))}})))))

(defn local-offer [m [op name value :as form]]
  (case op
    console:out (model/listen m form)
    define (if (:numeric? m) (throw (ex-info "Use domain for numbers" {})) (model/offer m form))
    domain (do
             (when-not (and (:numeric? m) (= 3 (count form)) (get-in m [:selectors name])
                            (small? value) (not (some #{value} (get-in m [:labels name]))))
               (throw (ex-info "Expected a new integer for a declared input" {:form form})))
             (-> m (update-in [:labels name] (fnil conj []) value)
                 (update :numeric-offers (fnil conj []) form)))
    (throw (ex-info "Unexpected live offer" {:form form}))))

(defn structural-coverage? [{:keys [choices ports]}]
  ;; Sufficient, deliberately conservative. Single-literal proofs from
  ;; this revision must leave at most one tuple. This only bypasses an
  ;; optimization. The normal selector still checks each proof in its World.
  (and ports
       (every? (fn [{:keys [cell values]}]
                 (let [entries (get-in ports [cell :entries])]
                   (not (next (remove #(contains? entries {cell %}) values)))))
               choices)))

(defn offsets [{:keys [choices implementations]}]
  (into {} (for [form implementations
                 :let [{:keys [name label op k]} (operation form)]
                 :when (and (= name (last choices)) (#{'+ '-} op))]
             [label (if (= op '+) k (- k))])))

(defn local-route [env cur]
  (let [routed (route env nil cur)
        state (get-in routed ready)
        {:keys [input port] :as rule} (:local cur)
        choices (:choices state)
        final (peek choices)
        inverse (cond
                  port (:offsets rule)
                  (and input (seq (:values final)) (not (structural-coverage? state)))
                  (offsets (:source rule)))]
    (if (or (= :numeric inverse) (seq inverse))
      (let [selector (cond port (:local env)
                           (:ports state) (:gate env)
                           :else (:offset env))]
        (assoc-in routed ready
                  (-> state
                      (assoc :inverse {:port port :input input :offsets inverse :delegate (:choose final)})
                      (assoc-in [:choices (dec (count choices)) :choose] selector))))
      routed)))

(defn local-snapshot [m]
  (cond-> (model/snapshot m)
    (:numeric? m) (assoc-in [:revision :numeric-offers] (:numeric-offers m))
    (:inverse-input m) (assoc :local {:input (:inverse-input m)
                                      :source (select-keys m [:choices :implementations])})
    (:demand m) (assoc :local {:port (:demand m)
                               :offsets (if (:numeric? m) :numeric (offsets m))})))

(defn domain-items [[op name values :as form]]
  (if (= 'domain op)
    (do
      (when-not (and (= 3 (count form)) (seq? values) (= 'list (first values)) (next values))
        (throw (ex-info "Expected (domain name (list integers ...))" {:form form})))
      (map #(list 'domain name %) (rest values)))
    [form]))

(defn local-items [forms]
  (lazy-seq
   (when-let [xs (seq forms)]
     (concat (domain-items (first xs)) (local-items (rest xs))))))

(defn local-run [env arm lines]
  (let [[prefix more] (split-with #(not (#{'constraint:+ '<->} (first %))) lines)
        m (local-header (:lib env) (concat prefix [(first more)]) arm)
        run (resume (:lib env) #(local-route env %) (:solve tools) (if (= arm :fresh) :fresh :reuse))]
    (loop [m m xs (local-items (rest more)) trace []]
      (let [cur (local-snapshot m)
            out (run cur)
            turn (model/publish m cur out)
            row (merge (select-keys out [:status :answers :tells :recoveries :pruned]) (meta out))
            rows (conj trace row)]
        (if (or (= :satisfied (:status out)) (empty? xs))
          {:trace rows
           :console (vec (for [request (:requests turn) :when (= :search.stream/print (:boundary/kind request))]
                           (#'stream/render m (:session turn) (:boundary/payload request))))}
          (recur (local-offer m (first xs)) (rest xs) rows))))))

(declare local-controls replay-check)

(defn local-main [env [file & opts]]
  (let [env (update env :lib stream/console)]
    (case file
      "heap" ((load-file (str (sibling "ddb-local-heap.clj"))) env opts)
      "check" (do (load-file (str (sibling "ddb-local-check.clj"))) (local-controls env))
      "replay" (do (load-file (str (sibling "ddb-local-check.clj"))) (replay-check (first opts) 5))
      "bench" ((load-file (str (sibling "ddb-local-check.clj"))) env opts)
      (let [adaptive? (= file "adaptive")
            input (if adaptive? (first opts) file)
            library (cond-> (local-lib env) adaptive? adaptive-lib)]
        (with-open [r (io/reader (if (= input "-") *in* input))]
          (let [{:keys [trace console]} (local-run library (if adaptive? :adaptive :local) (#'stream/lines r))]
            (doseq [lines console] (run! prn lines))
            (prn (select-keys (peek trace) [:status :answers]))))))))
local-main
