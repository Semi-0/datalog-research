(require '[propagators.compiler-2.language.ast :as ast] '[propagators.cells.cell :as cell])
(defn form [x]
  (case (ast/type x)
    :sequence (mapv form (ast/body x))
    :apply (apply list (form (ast/operator x)) (map form (ast/args x)))
    :literal (ast/value x)
    :symbol (ast/name x)
    :def (list 'define (ast/name x) (form (ast/body x)))
    :if (list 'if (form (ast/condition x)) (form (ast/then-expression x)) (form (ast/else-expression x)))
    (ast/type x)))
(require '[search.adapter :as s] '[propagators.graph :as graph] '[propagators.ids :as ids]
         '[propagators.compiler-2.runtime.application :as app] '[propagators.compiler-2.model.closure-value :as cv]
         '[propagators.propagator :as p] '[propagators.network :as n] '[propagators.compiler-2.runtime.declaration-effects :as ef])
(def cursor (s/cursor (s/prepare) "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))"))
(def ^:dynamic *phase* :driver)
(def ^:dynamic *plan* 0)
(def ^:dynamic *group* nil)
(def plans (java.util.IdentityHashMap.))
(def events (volatile! []))
(def ks (volatile! []))
(def writes (volatile! []))
(def names (volatile! {}))
(require '[propagators.runner :as runner])
;; Physical entries distinguish the temporary compiler view from replay of the same ID.
(def installed (java.util.IdentityHashMap.))
(def selected (volatile! {}))
(def invoked (volatile! {}))
(defn run-census []
  (let [a @#'s/application v @#'s/invoke make p/construct-propagator evaluate runner/evaluate-propagator d ids/derived-id g graph/assoc-graph b @#'app/compile-body]
    (with-redefs [s/application (fn [n f]
                                  (binding [*phase* :prepare *plan* (inc (.size plans))]
                                    (vswap! names assoc *plan* (:gur.flat/name f))
                                    (let [r (a n f)] (.put plans r *plan*) r)))
                  s/invoke (fn [x arg] (binding [*phase* :invoke *plan* (.get plans x)] (v x arg)))
                  app/compile-body (fn [& args]
                                     (prn :body *plan* (form (cv/closure-body (last args)))) (apply b args))
                  graph/assoc-graph (fn [gr id node]
                                      (vswap! writes conj [*group* gr id node]) (g gr id node))
                  ids/derived-id (fn [k] (vswap! ks conj [*plan* *phase* k]) (d k))
                  runner/evaluate-propagator
                  (fn [id net k]
                    (let [i (.get installed (n/network-env-lookup net id))]
                      (vswap! selected update i (fnil inc 0))
                      (evaluate id net k)))
                  p/construct-propagator
                  (fn [& args] (let [f (apply make args)]
                                 (if (= 5 (count args))
                                   (fn [net]
                                     (binding [*group* (count @events)]
                                       (vswap! events conj [*plan* *phase* (first args) (second args) (boolean (n/network-dict-entry net ef/buffer-key)) (vec (nth args 3)) (vec (nth args 4))])
                                       (let [i *group*
                                             [pid label activate ins outs] args
                                             wrapped (with-meta (fn [x y g]
                                                                  (vswap! invoked update i (fnil inc 0))
                                                                  (activate x y g))
                                                       (meta activate))
                                             [id result :as pair] ((make pid label wrapped ins outs) net)]
                                         (.put installed (n/network-env-lookup result id) *group*)
                                         pair))) f)))]
      (loop [c cursor i 0]
        (if (= :running (get-in c [:machine :status]))
          (do (assert (< i 50)) (recur (s/step c) (inc i)))
          (do (assert (= 50 i)) (assert (= [[4]] (get-in c [:machine :done :answers]))) c))))))
(run-census)
(assert (= (.size installed) (count @events)))
(let [observations (map-indexed
                    (fn [i [_ _ id role buffered?]]
                      [(if (vector? role) (first role) role) buffered? (get @selected i 0) (get @invoked i 0) id])
                    @events)
      count-by (fn [xs]
                 {:installed (count xs)
                  :selected (count (filter #(pos? (nth % 2)) xs))
                  :evaluations (reduce + (map #(nth % 2) xs))
                  :called (count (filter #(pos? (nth % 3)) xs))
                  :calls (reduce + (map #(nth % 3) xs))})]
  (prn :untracked-evaluations (get @selected nil 0))
  (prn :distinct-unscheduled-ids (count (remove (set (map last (filter #(pos? (nth % 2)) observations)))
                                                (set (map last observations)))))
  (doseq [[buffered? rows] (group-by second observations)]
    (prn :view (if buffered? :compiler :outside) (count-by rows))
    (doseq [[role xs] (sort-by (comp - count val) (group-by first rows))]
      (prn :activity buffered? role (count-by xs)))))

(prn :plans (.size plans) :installs (count @events) :ids (count (set (map #(nth % 2) @events))) :writes (count @writes) :keys (count @ks))
(doseq [[k xs] (sort-by (comp - count val) (group-by first @events))]
  (prn :plan k (count xs) (frequencies (map second xs)) (count (set (map #(nth % 2) xs))) (count (filter #(nth % 4) xs))))
(doseq [[k xs] (sort-by (comp - count val) (group-by #(let [v (nth % 3)] (if (vector? v) (first v) v)) @events))]
  (prn :role k (count xs) (count (filter #(nth % 4) xs)) (count (set (map #(nth % 2) xs)))))

(doseq [[id entry] (n/net-env (:network cursor))
        :when (cell/cell? entry)
        :let [f (cell/cell-strongest entry)]
        :when (map? f)
        [i label] @names :when (= (:gur.flat/name f) label)]
  (when (symbol? (cell/cell-name entry)) (prn :label i (cell/cell-name entry))))
(prn :graph-versions (count (filter first @writes)) (count (remove first @writes)))
(def ^com.sun.management.ThreadMXBean mx (java.lang.management.ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes mx))
(defn dissect [k]
  (let [t (alloc)
        out (StringBuilder. 128)
        fast? (#'ids/append-part out k)
        a (alloc)
        text (if fast? (.toString out) (pr-str k))
        b (alloc)
        bytes (.getBytes ^String text "UTF-8")
        c (alloc)
        uuid (java.util.UUID/nameUUIDFromBytes bytes)
        d (alloc)
        result (ids/->NodeId uuid)
        e (alloc)]
    [result [(- a t) (- b a) (- c b) (- d c) (- e d) (alength bytes) (if fast? 0 1)]]))
(defn check-ids []
  (let [keys (mapv last @ks) gold (mapv ids/derived-id keys)]
    (dotimes [_ 7] (run! dissect keys))
    (dotimes [_ 3]
      (let [a (alloc) fresh (mapv ids/derived-id keys) b (alloc)
            samples (mapv dissect keys)]
        (assert (= fresh gold (mapv first samples)))
        (prn :ids (count keys) (count (set keys)) (count (set gold)) (- b a) :parts (reduce #(mapv + %1 %2) (map second samples)))))))
(defn replay-graph [groups temp?]
  (let [t (alloc)]
    (doseq [xs groups]
      (let [g (second (first xs))
            result (if temp?
                     (persistent! (reduce (fn [m [_ _ id v]] (assoc! m id v)) (transient g) xs))
                     (reduce (fn [m [_ _ id v]] (assoc m id v)) g xs))]
        result))
    (- (alloc) t)))
(defn check-graphs []
  (let [groups (mapv vec (partition-by first (filter first @writes)))]
    (prn :groups (count groups) :writes (reduce + (map count groups)) :versions (reduce + (map #(dec (count %)) groups)))
    (doseq [xs groups]
      (let [g (second (first xs))
            p (reduce (fn [m [_ _ id v]] (assoc m id v)) g xs)
            tr (persistent! (reduce (fn [m [_ _ id v]] (assoc! m id v)) (transient g) xs))]
        (assert (= p tr))
        (assert (= p (apply graph/assoc-graph (rest (last xs)))))))
    (dotimes [i 12]
      (let [x (replay-graph groups false) y (replay-graph groups true)]
        (when (> i 6) (prn :map-only x y))))))
(check-ids)
(check-graphs)
(let [groups (vals (group-by #(nth % 2) @events))
      singles (filter #(= 1 (count %)) groups)
      buffered? #(nth % 4)
      modes (fn [xs] [(count (filter buffered? xs)) (count (remove buffered? xs))])
      one-of-each (filter #(= [1 1] (modes %)) groups)]
  (prn :multiplicity (frequencies (map modes groups)))
  (prn :pairs (count one-of-each) :same-role-ports
       (count (filter (fn [[a b]] (= (select-keys a [3 5 6]) (select-keys b [3 5 6]))) one-of-each))
       :same-plan (count (filter #(apply = (map first %)) one-of-each)))
  (prn :port-changes
       (frequencies (for [[a b] one-of-each]
                      (cond
                        (not= (nth a 3) (nth b 3)) :different-role
                        (= (subvec a 5) (subvec b 5)) :same
                        (apply = (map #(mapv frequencies (subvec % 5)) [a b])) :order
                        (apply = (map #(mapv set (subvec % 5)) [a b])) :multiplicity
                        :else :different))))
  (prn :isolated (count singles)))
(prn :graph-keys (frequencies
                  (for [[group g id node] @writes]
                    [(cond group :installer (vector? id) :relationship :else :network)
                     (if (contains? g id) :existing :new)])))
(prn :outside (frequencies (for [[group g id node] @writes :when (nil? group)]
                             (cond (nil? (get g id)) :new (= (:inputs node) (:inputs (get g id))) :outputs :else :inputs))))
(prn :duplicates-by-key
     (let [groups (vals (group-by last @ks))]
       (reduce (fn [[c b] entries]
                 (let [n (dec (count entries)) k (last (first entries))]
                   [(+ c n) (+ b (* n (reduce + (take 5 (second (dissect k))))))]))
               [0 0] groups)))
(shutdown-agents)
