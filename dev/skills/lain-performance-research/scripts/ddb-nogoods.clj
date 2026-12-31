;; Bounded experiment with finite domains, a single fixed root, no external
;; evidence and no branch limits. Re-use the driver's proof checker.
(require '[search.adapter :as s] '[search.proof :as proof] '[benchmarks.cases :as cases])
(defn subset-row? [row assignment]
  (= row (select-keys assignment (keys row))))

;; If each value of a pivot is refuted by a subset of prefix + that value,
;; a shorter reason covers the entire prefix. Never infer a domain from hits.
(defn shorten [entries domains root]
  (some
   (fn [[row context]]
     (when (= #{} context)
       (some
        (fn [pivot]
          (let [values (domains pivot)
                prefix (dissoc row pivot)
                failures (mapv (fn [v]
                                 (let [proposal (assoc prefix pivot v)]
                                   (some (fn [[r ctx]]
                                           (when (and (= #{} ctx) (contains? r pivot) (subset-row? r proposal))
                                             {:root-id root :kind :failure :context ctx :literals r}))
                                         entries))) values)]
            (when (and (seq values) (every? some? failures))
              (let [checked (proof/coverage {:source pivot :values values :remaining []
                                             :root-id root :prefix prefix :successful? false} failures)
                    reason (dissoc (:literals checked) pivot)]
                (assert (subset-row? reason prefix))
                (assoc (into {} (remove (fn [[r ctx]] (and (= #{} ctx) (subset-row? reason r)))) entries)
                       reason (:context checked))))))
        (keys row)))) entries))

(defn size [table]
  [(count table) (reduce + (map count (keys table)))])
(defn minimize [entries domains root]
  (loop [rows entries]
    (if-let [smaller (shorten rows domains root)]
      (do (assert (< (second (size smaller)) (second (size rows)))) (recur smaller))
      rows)))

(def path [:machine :ready 0 :state])
(defn online-step [domains root cur]
  (let [next-cur (s/step cur)
        prev (get-in cur path)
        state (get-in next-cur path)
        {:keys [root-id entries]} (:knowledge state)]
    (if (or (empty? entries) (= entries (get-in prev [:knowledge :entries])))
      next-cur
      (do (assert (= root root-id))
          (assoc-in next-cur (into path [:knowledge :entries]) (minimize entries domains root))))))
(defn run-search
  ([cur] (run-search cur s/step))
  ([cur advance]
   (loop [c cur]
     (if (= :running (get-in c [:machine :status]))
       (do (assert (< (get-in c [:machine :steps]) 10000)) (recur (advance c)))
       (get-in c [:machine :done])))))

(defn forbidden? [table m] (boolean (some #(subset-row? % m) (keys table))))
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn cost [f expected]
  (let [t (.getCurrentThreadCpuTime clock)
        b (.getCurrentThreadAllocatedBytes clock)
        result (f)
        bytes (- (.getCurrentThreadAllocatedBytes clock) b)
        ns-elapsed (- (.getCurrentThreadCpuTime clock) t)]
    (assert (= result expected)) [bytes ns-elapsed]))
(defn compare-cost [old new ref trial]
  (let [samples (for [i (range 13)]
                  (if (even? i) [(cost old ref) (cost new trial)]
                      (let [r (cost new trial)] [(cost old ref) r])))
        pairs (drop 4 (vec samples))]
    (mapv (fn [arm] (mapv (fn [metric] (nth (sort (map #(get-in % [arm metric]) pairs)) 4)) [0 1])) [0 1])))
(defn inspect [library label fixture]
  (let [cur (s/cursor library (cases/source fixture))
        state (get-in cur path)
        domains (into {} (map (juxt :cell :values) (:choices state)))
        root (get-in state [:knowledge :root-id])
        {:keys [knowledge outputs resolutions] :as cold} (run-search cur)
        fresh #(run-search cur (partial online-step domains root))
        online (fresh)
        oracle (set (cases/oracle fixture))
        xs (cases/domain fixture)
        compact (minimize knowledge domains root)
        same-order #(run-search (assoc-in cur (into path [:knowledge :entries]) %))
        replay (fn [table]
                 (let [[a b c] (:choices state)]
                   (run-search (assoc-in cur path (-> state
                                                      (assoc :choices [b a c])
                                                      (assoc-in [:knowledge :entries] table))))))
        baseline (replay knowledge)
        trial (replay compact)
        names (zipmap outputs [:a :b :c])
        describe (fn [rows] (mapv #(into (sorted-map) (map (fn [[k v]] [(names k) v])) %) (keys rows)))]
    (assert (and root (= 3 (count domains)) (every? #(= #{} %) (vals knowledge))))
    (doseq [out [cold online baseline trial]]
      (assert (= (:status cold) (:status out)))
      (assert (= oracle (set (:answers out))))
      (assert (cases/sound? out oracle)))
    (assert (= (:answers cold) (:answers online)))
    (assert (= (:answers baseline) (:answers trial)))
    (doseq [a xs b xs c xs]
      (let [assignment (zipmap outputs [a b c])]
        (assert (= (forbidden? knowledge assignment) (forbidden? compact assignment)))))
    (prn label :resolution resolutions :rows+literals [(size knowledge) (size compact)]
         :online-tells [(:tells cold) (:tells online)] :replay-tells [(:tells baseline) (:tells trial)]
         :pruned [(:pruned baseline) (:pruned trial)] :answers (count oracle))
    (when (#{:four :many} label)
      (let [old (same-order knowledge) new (same-order compact)]
        (assert (= (:answers old) (:answers new) (:answers cold)))
        (assert (= (:status old) (:status new) (:status cold)))
        (prn :same-order-tells [(:tells old) (:tells new)])
        (when (= label :four)
          (assert (= [[6 9] [6 6]] [(size knowledge) (size compact)]))
          (assert (= [9 6] [(:tells baseline) (:tells trial)]))
          (prn :online-cost (compare-cost #(run-search cur) fresh cold online))
          (prn :same-order-cost (compare-cost #(same-order knowledge) #(same-order (minimize knowledge domains root)) old new)))
        (prn :reordered-cost (compare-cost #(replay knowledge) #(replay (minimize knowledge domains root)) baseline trial))))
    (when (<= (count knowledge) 8) (prn :original (describe knowledge) :shortened (describe compact)))))
(try
  (let [library (s/prepare)]
    (assert (nil? (shorten {{:a 1} #{} {:a 2 :b 1} #{}} {:a [1 2 3] :b [1 2]} :root)))
    (assert (nil? (shorten {{:a 1} #{:external} {:a 2 :b 1} #{}} {:a [1 2] :b [1 2]} :root)))
    (doseq [[label n expr valid?]
            [[:pair 2 "(or (> (+ a b) 2) (> c 2))" (fn [a b _] (> (+ a b) 2))]
             [:exception 2 "(or (> (+ a b) 2) (= c 2))" (fn [a b c] (or (> (+ a b) 2) (= c 2)))]
             [:either 2 "(and (> a 1) (> b 1))" (fn [a b _] (and (> a 1) (> b 1)))]
             [:four 4 "(and (> a 3) (> b 3))" (fn [a b _] (and (> a 3) (> b 3)))]
             [:many 4 "(and (> a 1) (> b 3))" (fn [a b _] (and (> a 1) (> b 3)))]
             [:factor 2 "(or (> a 1) (and (> b 1) (> c 1)))" (fn [a b c] (or (> a 1) (and (> b 1) (> c 1))))]]]
      (inspect library label {:n n :expr expr :valid? valid?})))
  (finally (shutdown-agents)))
