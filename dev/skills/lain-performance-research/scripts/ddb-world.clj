;; Dedicated JVM only. Bind these hooks before search.adapter captures its
;; session primitives. Both arms share the same library and question.
(require '[world.primitives :as world] '[world.situations :as sit] '[search.proof :as proof]
         '[propagators.datastructures.compound-object.core :as co]
         '[propagators.compiler-2.runtime.supported-application.runtime :as rt]
         '[propagators.compiler-2.runtime.supported-application.ports :as ports]
         '[propagators.gur.flat :as gur] '[propagators.network :as net]
         '[propagators.graph :as graph] '[propagators.cells.cell :as cell] '[propagators.ids :as ids])
(def ^:dynamic *arms* #{})
(def ^:dynamic *hits* nil)
(def ^:dynamic *memo* nil)
(defn hit! [k] (when *hits* (vswap! *hits* update k (fnil inc 0))))
(def old-child world/child)
(def old-facts sit/assignments)
(def old-root sit/root-id)
(def old-match proof/match)
(def old-map co/map-compound-object)
(def old-candidate @#'rt/candidate-effects)
;; A. Build the public slot relation directly, maintaining the existing
;; cell/graph indexes so reflective access and later writes stay native.
(def blank (graph/blank-node))
(defn packed [m]
  (if (some co/internal-slot-key? (keys m))
    (old-map m)
    (let [g (transient {}) e (transient {}) d (transient {}) idx (transient {})]
      ;; Use the transient return values even if the representation changes.
      (loop [items (seq m) g g e e d d idx idx]
        (if-let [[k v] (first items)]
          (let [id (ids/new-node-id)]
            (recur (next items) (assoc! g id blank) (assoc! e id (cell/cell v v))
                   (assoc! d k id) (assoc! idx k #{})))
          (net/net (persistent! g) (persistent! e)
                   (persistent! (assoc! d co/slot-index-key (persistent! idx)))))))))
;; B. Share the immutable assignment index by parent, alongside each
;; ordinary checkpoint. Metadata never participates in value equality.
(defn inherited [s]
  (let [[w a parent :as index] (::index (meta s))]
    (when (and index (identical? w (:world s)) (identical? a (:action s))
               (identical? parent (:parent s))) index)))
(defn assignments [s] (if-let [row (inherited s)] (nth row 3) (old-facts s)))
(defn origin [s] (if-let [row (inherited s)] (nth row 4) (old-root s)))
(defn indexed-child [s a]
  (let [child (old-child s a)
        prior (assignments s)
        m (if (= :tell (:op a))
            (let [key (world/cell-id (:world child) (:cell a))]
              (if (contains? prior key) prior (assoc prior key (:value a)))) prior)]
    (with-meta child {::index [(:world child) a s m (origin s)]})))
;; C. Join active literals with postings for each proof's first literal.
;; Preserve the original table's tie order and validate all other premises.
(defn postings [entries]
  (reduce-kv (fn [m rank [lits context]]
               (update m (first lits) (fnil conj []) [rank lits context]))
             {} (vec entries)))
(defn indexed-match [knowledge s assignment]
  (when (= (:root-id knowledge) (sit/root-id s))
    (let [entries (:entries knowledge)
          [last-entries index] @*memo*
          table (if (and index (identical? entries last-entries)) index
                    (let [p (postings entries)] (vreset! *memo* [entries p]) p))
          candidates (reduce (fn [v entry] (into v (get table entry))) (vec (get table nil)) assignment)]
      (some (fn [[_ literals context]]
              (when (and (= literals (select-keys assignment (keys literals)))
                         (world/current-evidence? (world/network (:world s)) context))
                {:kind :failure :root-id (:root-id knowledge) :literals literals :context context}))
            (sort-by first candidates)))))
;; D. Treat a declared private frame as an installation fact. Its ordinary
;; input copies, gates and publishers remain responsible for live updates.
(defn incremental [v ctx inv out]
  (let [plan (ports/plan ctx v inv out) n (:network ctx)
        key (gur/application-key (:callable-id plan) (:invocation plan) (:output plan))]
    (if (and (contains? (:env n) (:callable-id plan)) (gur/frame-declared? n key))
      (do (hit! :existing) [])
      (do (hit! :install) (old-candidate v ctx inv out)))))
;; One indexed join against the newly supplied assignment. Intern literals
;; so Leapfrog's text ordering cannot equate different types or identities.
(require '[leapfrog-pure :as lf])
(defn trie-index [entries]
  (let [rows (vec entries)
        symbols (zipmap (distinct (map (comp first key) rows)) (range))
        trie (lf/make-relation :proofs [:token :rank]
                               (map-indexed (fn [i [lits _]] [(symbols (first lits)) i]) rows))]
    [symbols trie rows]))
(defn joined [knowledge s assignment]
  (when (= (:root-id knowledge) (sit/root-id s))
    (let [entries (:entries knowledge)
          [last-entries index] @*memo*
          [dictionary trie rows] (if (and index (identical? entries last-entries)) index
                                     (let [p (trie-index entries)] (vreset! *memo* [entries p]) p))
          tokens (keep #(when-let [x (dictionary %)] [x]) (cons nil (seq assignment)))
          active (lf/make-relation :active [:token] tokens)
          ids (map second (lf/lftj [active trie] [:token :rank] :tuples))]
      (some (fn [i] (let [[literals context] (rows i)]
                      (when (and (= literals (select-keys assignment (keys literals)))
                                 (world/current-evidence? (world/network (:world s)) context))
                        {:kind :failure :root-id (:root-id knowledge) :literals literals :context context})))
            (sort ids)))))
;; Restrict this cursor to LFTJ, which opens only the current value.
;; Preserve the trie node for iter-open, and seek in the ordered map.
(defn remaining [it] (if (contains? it ::tail) (::tail it) (seq (:node it))))
(defn cursor-seek [it target]
  (let [head (first (remaining it))]
    (if (and head (neg? (lf/key-cmp (key head) target)))
      (assoc it ::tail (subseq (:node it) >= target)) it)))
(defn fast-join [f]
  (with-redefs [lf/iter-key #(some-> % remaining first key)
                lf/iter-next #(assoc % ::tail (next (remaining %)))
                lf/iter-end? #(not (seq (remaining %)))
                lf/iter-seek cursor-seek] (f)))
;; A second representation for the two fixed TTMS layer schemas. Reuse
;; only deterministic slot addresses and empty topology. Values stay local.
(require '[propagators.datastructures.support-collection :as support])
(def project @#'support/project-layers)
(defn skeleton [layers] (net/net-with-env (project layers) {}))
(def pair (skeleton {:base nil :support nil}))
(def triple (skeleton {:base nil :support nil :premise-state nil}))
(defn projection [m]
  (if (and (*arms* :shape) (contains? m :base) (contains? m :support)
           (= (count m) (if (contains? m :premise-state) 3 2)))
    (let [n (if (= 2 (count m)) pair triple)]
      (hit! :projection)
      (net/net-with-env n (reduce-kv (fn [e k v] (assoc e (get (:dict n) k) (cell/cell v v))) {} m)))
    (project m)))
(defn child [s a] (if (*arms* :b) (do (hit! :child) (indexed-child s a)) (old-child s a)))
(defn facts [s] (if (*arms* :b) (do (hit! :facts) (assignments s)) (old-facts s)))
(defn root [s] (if (*arms* :b) (origin s) (old-root s)))
(defn match [k s a] (cond (*arms* :lf) (do (hit! :join) (joined k s a)) (*arms* :c) (do (hit! :match) (indexed-match k s a)) :else (old-match k s a)))
(defn mapping [m] (if (*arms* :a) (do (hit! :compound) (packed m)) (old-map m)))
(defn candidate [v ctx inv out] (if (*arms* :d) (incremental v ctx inv out) (old-candidate v ctx inv out)))
(defn hooked [f]
  (with-redefs [world/child child sit/assignments facts sit/root-id root proof/match match
                co/map-compound-object mapping rt/candidate-effects candidate support/project-layers projection] (f)))
(hooked #(require '[search.adapter :as s] '[tests.ddb-test :as d] '[benchmarks.cases :as cases] '[clojure.java.io :as io]))
(def library (hooked #(s/prepare)))
(defn solve [cur]
  (loop [c cur i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i 10000)) (recur (s/step c) (inc i))) (:machine c))))
(def four "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))")
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(defn sample [arms cur]
  (binding [*arms* arms]
    (let [a (.getCurrentThreadAllocatedBytes clock) b (.getCurrentThreadCpuTime clock)
          result (binding [*memo* (volatile! nil)] (solve cur))
          cpu (- (.getCurrentThreadCpuTime clock) b) allocated (- (.getCurrentThreadAllocatedBytes clock) a)]
      [result allocated cpu])))
(defn verify [arms cur]
  (let [hits (volatile! {})
        ref (@#'d/finish-cursor cur)
        trial (binding [*arms* arms *hits* hits *memo* (volatile! nil)] (@#'d/finish-cursor cur))]
    (prn :validation @hits :machine (= (first ref) (first trial)) :events (= (second ref) (second trial)))
    (assert (= ref trial))
    (first ref)))
(defn med [v] (nth (sort v) (quot (count v) 2)))
(defn bench [arms label src]
  (let [cur (s/cursor library src) _ (prn :case label) gold (verify arms cur)
        data (mapv (fn [i]
                     (let [order (if (even? i) [#{} arms] [arms #{}])
                           pair (mapv #(sample % cur) order)]
                       (assert (every? #(= gold (first %)) pair))
                       (if (even? i) pair (vec (reverse pair))))) (range 14))
        rows (drop 4 data)]
    (prn :trial arms label
         (mapv (fn [arm] (mapv (fn [j] (med (map #(get-in % [arm j]) rows))) [1 2])) [0 1])
         :wins (mapv (fn [j] (count (filter #(< (get-in % [1 j]) (get-in % [0 j])) rows))) [1 2]))
    (flush)))
;; Index construction is measured separately from repeated matches on an
;; unchanged table. Search trials above include every rebuild.
(defn cost [reps f]
  (let [a (.getCurrentThreadAllocatedBytes clock) b (.getCurrentThreadCpuTime clock)]
    (dotimes [_ reps] (f))
    (let [cpu (- (.getCurrentThreadCpuTime clock) b)]
      [(quot (- (.getCurrentThreadAllocatedBytes clock) a) reps) (quot cpu reps)])))
(defn conflicts []
  (let [w (world/current (world/start library))
        s {:world w :parent :none :action :initial}
        id (sit/root-id s)
        [a b] (repeatedly 2 ids/new-node-id)
        stale #{{:source a :timestamp 1 :premises-status :active}}
        check (fn [entries current]
                (let [k {:root-id id :entries entries}
                      prior (old-match k s current)]
                  (doseq [f [indexed-match joined]]
                    (binding [*memo* (volatile! nil)]
                      (assert (= prior (f k s current)))
                      (assert (nil? (f (assoc k :root-id :other) s current)))))))]
    (doseq [m [{} {a false} {a false b 2} {a 1 b 2} {a "1"}]]
      (check {{a false} #{} {a 1} stale {b 2} #{} {a false b 2} #{}} m)
      (check {{} #{} {a false} #{}} m)
      (check {} m))
    (doseq [size [8 128 1024]]
      (let [entries (into {} (for [i (range size)] [{a i b :left} #{}]))
            k {:root-id id :entries entries}
            query (key (last entries))
            expected (old-match k s query)]
        (assert (some? expected))
        (doseq [[tag f] [[:scan old-match] [:postings indexed-match] [:leapfrog joined]]]
          (binding [*memo* (volatile! nil)]
            (let [fresh #(binding [*memo* (volatile! nil)] (f k s query))
                  warm #(f k s query)
                  _ (assert (= expected (fresh) (warm)))
                  samples (mapv (fn [_] [(cost 1 fresh) (cost 12 warm)]) (range 14))]
              (prn :conflicts size tag
                   (mapv (fn [arm] (mapv (fn [metric] (med (map #(get-in % [arm metric]) (drop 5 samples)))) [0 1])) [0 1])))))))))
(def questions (concat (for [c cases/cases] [(:case c) (cases/source c) (set (cases/oracle c))])
                       [[:chain (slurp (io/resource "examples/hypotheses.lain")) '#{[plus-ten triple minus-four]}]
                        [:skip "(ddb:solve '[(define a ((hypo-net 'one) [x] (+ x 1))) (define a ((hypo-net 'two) [x] (+ x 2))) (define unused ((hypo-net 'red) [x] x)) (define unused ((hypo-net 'blue) [x] x)) (require (= (a 0) 2))])" '#{[two red] [two blue]}]]))
(require '[clojure.test :as t])
(defn check-all [arms tests?]
  (hooked
   (fn []
     (doseq [[k source oracle] questions]
       (prn :checking k)
       (let [r (verify arms (s/cursor library source))]
         (assert (= oracle (set (get-in r [:done :answers]))))
         (when (= k :skip) (assert (pos? (get-in r [:done :jumps]))))))
     (when tests? (let [suites '[propagators.experimental.ttms-application-test
                                 propagators.compiler-2-supported-publication-test
                                 propagators.compiler-2-supported-compound-if-test
                                 propagators.compound-object-network-slot-test
                                 propagators.compiler-2-live-environment-test tests.ddb-test tests.world-test]]
                    (run! require suites)
                    (binding [*arms* arms *memo* (volatile! nil)]
                      (let [result (apply t/run-tests suites)]
                        (assert (zero? (+ (:fail result) (:error result)))))))))))
(defn measure [arms]
  (hooked (fn []
            (doseq [[k source] [[:four four] [:irrelevant (cases/source (second cases/cases))]
                                [:chain (slurp (io/resource "examples/hypotheses.lain"))]]]
              (bench arms k source)))))
(try
  (let [[mode & args] *command-line-args* arms (set (map keyword args))]
    (when (or (not-every? #{:a :b :c :d :lf :shape} arms)
              (and (arms :c) (arms :lf))
              (and (#{"index" "seek"} mode) (seq args)))
      (throw (ex-info "Invalid world experiment arms" {:mode mode :arms arms})))
    (case mode
      "verify" (check-all arms false)
      "check" (check-all arms true)
      "bench" (measure arms)
      "index" (conflicts)
      "seek" (fast-join conflicts)))
  (finally (shutdown-agents)))
