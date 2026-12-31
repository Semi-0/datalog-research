;; One open stream in the stock World session. Never retain a World,
;; a continuation, an effect request or an exhaustion proof between offers.
(require '[search.adapter :as search] '[search.hypotheses :as hypo]
         '[world.primitives :as world] '[propagators.compiler-2.session :as session])

(def inc-ready [:machine :ready 0 :state])

(defn local-value? [scope form]
  ;; A certificate for value-only code. Unknown operations, including
  ;; topology queries, host effects and unbound lexical names, fail closed.
  (cond
    (symbol? form) (contains? scope form)
    (seq? form)
    (let [[op arg & body] form]
      (case op
        quote (and (symbol? arg) (empty? body))
        (network let-cell)
        (and (vector? arg) (every? symbol? arg)
             (every? #(local-value? (into scope arg) %) body))
        (and (or (contains? '#{+ - * = < > <= >= not if when switch
                               cons list car cdr -> <-> p:slot} op)
                 (local-value? scope op))
             (every? #(local-value? scope %) (rest form)))))
    :else (or (number? form) (string? form) (boolean? form))))

(defn eligible? [{:keys [model revision] :as cur}]
  (let [{:keys [choices listener report closed]} revision
        {:keys [definitions implementations goal]} model
        scope (into (set choices) (keys definitions))
        test (:test (get-in cur inc-ready))]
    (and (:frame revision) (not closed) (:open test)
         (every? :wire (:checks test))
         (every? (fn [[_ value]]
                   (or (and (:first-answer test) (contains? (conj (set choices) goal) value))
                       (and (:first-answer test) (seq? value) (= 'data:vector (first value))
                            (every? #(or (number? %) (contains? definitions %)) (rest value)))
                       (and report (= value (list 'p:slot ''answers report))))) listener)
         (every? #(local-value? scope %) (vals definitions))
         (every? #(local-value? scope (:closure (hypo/candidate %))) implementations))))

(defn ordered-union [domains prior new]
  (let [rank (fn [tuple] (mapv (fn [v x] (.indexOf ^java.util.List v x)) domains tuple))]
    (vec (sort-by rank (into prior new)))))

(defn importable [s bank]
  (let [w (get-in s [:situation :world])
        allowed (into {} (for [{:keys [cell values]} (:choices s)] [cell (set values)]))]
    (into {} (filter (fn [[row context]]
                       (and (seq row) (every? (fn [[id v]] (contains? (get allowed id) v)) row)
                            (world/current-evidence? (world/network w) context))) bank))))

(defn appended [old domains]
  (when (= (count old) (count domains))
    (let [changes (keep-indexed #(when (not= %2 (old %1)) %1) domains)
          i (first changes)]
      (when (and i (not (next changes)) (seq (domains i))
                 (= (old i) (pop (domains i))))
        i))))

(defn open-solver [lib route-fn solve-fn arm]
  (let [previous (volatile! nil)
        declaration #(:compiler-2/declaration-id (session/binding-value lib %))
        failure (declaration 'ddb)
        learn (declaration 'learn-nogood)
        reuse (declaration 'reuse-nogood)]
    (fn [cur]
      (let [old @previous
            _ (vreset! previous nil)
            full (route-fn cur)
            state (get-in full inc-ready)
            domains (mapv :values (:choices state))
            key [(get-in cur [:revision :frame]) (:outputs state) (:test state)
                 (get-in cur [:model :definitions])]
            active (and (not= arm :fresh) (eligible? cur))
            forms (or (get-in cur [:revision :numeric-offers]) (get-in cur [:model :implementations]))
            i (when (and active (= key (:key old)) (seq forms)
                         (= (:forms old) (butlast forms))) (appended (:domains old) domains))
            ;; Only narrow the proposal cursor. All declarations, closures
            ;; and domain cells remain visible in the actual World.
            s (if i (assoc-in state [:choices i :values] [(peek (domains i))]) state)
            saved (when i (importable s (:bank old)))
            bank (volatile! (if i (:bank old) {}))
            hits (volatile! 0)
            ;; ddb:resolve also emits :kind :failure. Only a direct
            ;; contradiction followed by learning survives domain growth.
            direct (volatile! false)
            observer search/*event*
            observe (fn [id x]
                      (observer id x)
                      (let [{:keys [kind literals context]} (:proof x)]
                        (cond
                          (= id failure) (vreset! direct true)
                          (= id learn) (do
                                         (when (and @direct (= kind :failure) (< 0 (count literals) (count domains)))
                                           (vswap! bank assoc literals context))
                                         (vreset! direct false))
                          (and (= id reuse) (contains? saved literals)) (vswap! hits inc))))
            input (cond-> s (seq saved) (assoc-in [:knowledge :entries] saved))
            out (binding [search/*event* (if (and active (= arm :reuse)) observe observer)]
                  (solve-fn (assoc-in full inc-ready input)))
            ok (and active (#{:open :satisfied} (:status out)))
            result (cond
                     (and i (not ok)) (solve-fn full)
                     ;; Exhaustion of a slice says nothing about the whole domain.
                     i (assoc out :answers (ordered-union domains (:answers old) (:answers out))
                              :knowledge @bank)
                     :else out)]
        (when (and ok (= :open (:status out)))
          (vreset! previous {:key key :forms forms :domains domains :answers (:answers result) :bank @bank}))
        (with-meta result {:slice (when ok i) :hits @hits :saved (count saved) :bank (count @bank)})))))
open-solver
