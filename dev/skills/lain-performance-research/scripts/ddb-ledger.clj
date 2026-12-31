(require '[propagators.cells.cell :as cell]
         '[propagators.compiler-2.compiler.basis :as basis]
         '[propagators.compiler-2.compiler.cell-names :as names]
         '[propagators.compiler-2.language.contract :as contract]
         '[propagators.compiler-2.language.parser :as parser]
         '[propagators.compiler-2.runtime.declaration-effects :as effects]
         '[propagators.compiler-common.core :as common]
         '[propagators.datastructures.compound-object.core :as compound]
         '[propagators.graph :as graph]
         '[propagators.ids :as ids]
         '[propagators.network :as net]
         '[propagators.network-builder :as builder]
         '[propagators.network-patch :as patch]
         '[propagators.propagator :as prop]
         '[propagators.runner :as runner])
(import '[com.sun.management ThreadMXBean]
        '[java.lang.management ManagementFactory]
        '[java.util Arrays])

(def ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(def owner (Thread/currentThread))
(defn allocated ^long [] (.getCurrentThreadAllocatedBytes mx))

;; Attribute a byte to the innermost observed call. Index 0 is the enclosing
;; operation. The primitive arrays avoid building a tracing graph in the hot path.
(require '[propagators.datastructures.reducer-subnet :as reducer] '[propagators.cells.merge :as merge] '[propagators.cell-evaluator :as ce] '[propagators.helpers.task-queue :as tq])
(require '[propagators.datastructures.support-collection :as support])
(def chain? (= "chain" (first *command-line-args*)))
(def targets
  (cond-> [#'reducer/reducer-subnet? #'ce/evaluate-cell #'merge/strongest-value #'merge/cell-updated? #'tq/enqueue-all #'tq/merge-queues #'net/update-net-relationship #'ids/new-node-id #'cell/cell #'cell/map->Cell #'compound/add-slot-cell #'net/as-net #'net/assoc-net-node
           #'net/assoc-net-cell #'net/assoc-net-prop #'graph/blank-node
           #'graph/assoc-graph #'graph/link-edge #'prop/prop #'requiring-resolve
           #'parser/parse-string #'contract/declaration-key #'basis/stable-node-id
           #'basis/new-cell #'effects/begin #'effects/register-cell
           #'effects/emit-effect #'effects/emit-message #'effects/register-props
           #'names/assign #'common/compiled-map #'patch/normalize-activation-return
           #'runner/evaluate-propagator #'runner/evaluate-patches #'runner/apply-patch
           #'net/update-net-dict-entry #'net/assoc-net-dict-entry #'ids/derived-id #'builder/install-cell #'builder/install-propagator #'builder/run-propagators]
    chain? (conj #'support/project-layers #'support/observations #'support/undominated #'support/state-aware-projection)))
(def buckets (java.util.HashMap.))
(defn bucket ^long [k]
  (or (.get buckets k) (let [j (+ 2 (count targets) (.size buckets))]
                         (.put buckets k j) j)))
(defn kind [k] (cond (keyword? k) k (symbol? k) k (vector? k) (kind (first k)) :else :other))
(defn lookup [prefix]
  (let [slots (java.util.HashMap.)]
    (fn [key] (let [k (kind key)] (or (.get slots k)
                                      (let [id (bucket (str prefix k))] (.put slots k id) id))))))
(def patches (lookup "patch/"))
(def props (lookup "activation/"))
(def dicts (lookup "dict/"))
(def labels (into ["other" "install-propagator-body"] (map #(str (:name (meta %))) targets)))
(def totals (long-array 1024))
(def inclusive (long-array 1024))
(def calls (long-array 1024))
(def active (long-array 1))

(defmacro measured [slot expr]
  `(if (identical? owner (Thread/currentThread))
     (let [i# (int ~slot)
           parent# (int (aget ^"[J" active 0))
           _# (aset ^"[J" active 0 (long i#))
           t# (allocated)]
       (try ~expr
            (finally
              (let [d# (- (allocated) t#)]
                (aset ^"[J" inclusive i# (+ (aget ^"[J" inclusive i#) d#))
                (aset ^"[J" totals i# (+ (aget ^"[J" totals i#) d#))
                (aset ^"[J" totals parent# (- (aget ^"[J" totals parent#) d#))
                (aset ^"[J" calls i# (inc (aget ^"[J" calls i#)))
                (aset ^"[J" active 0 (long parent#))))))
     ~expr))

(defmacro fixed-wrapper [slot f]
  `(fn ~@(for [n (range 7)
               :let [args (vec (repeatedly n gensym))]]
           `(~args (measured ~slot (~f ~@args))))
     ([a# b# c# d# e# f# g# & more#]
      (measured ~slot (apply ~f a# b# c# d# e# f# g# more#)))))

(defn graph-write [g id node]
  (let [old (get g id)]
    (cond (nil? old) (if (and (empty? (:inputs node)) (empty? (:outputs node))) :new-empty :new-wired)
          (identical? node old) :identical
          (= node old) :equal
          (= (:inputs node) (:inputs old)) :changed-outputs
          (= (:outputs node) (:outputs old)) :changed-inputs
          :else :changed-both)))
(def writes (lookup "graph/"))
(defn hooks []
  (let [make prop/construct-propagator]
    (assoc (into {} (map-indexed (fn [i v]
                                   (let [f @v slot (+ 2 i)] [v (fixed-wrapper slot f)])) targets))
           #'graph/assoc-graph
           (let [orig graph/assoc-graph]
             (fn [g id n] (measured (writes (graph-write g id n)) (orig g id n))))
           #'runner/apply-patch
           (let [orig runner/apply-patch] (fn [e p g] (measured (patches (or (:op p) :message)) (orig e p g))))
           #'runner/evaluate-propagator
           (let [orig runner/evaluate-propagator] (fn [id g c] (measured (props (prop/prop-name (net/network-lookup-propagator g id))) (orig id g c))))
           #'net/update-net-dict-entry
           (let [orig net/update-net-dict-entry]
             (fn
               ([n k f] (measured (dicts k) (orig n k f)))
               ([n k f a] (measured (dicts k) (orig n k f a)))
               ([n k f a b] (measured (dicts k) (orig n k f a b)))
               ([n k f a b c] (measured (dicts k) (orig n k f a b c)))
               ([n k f a b c & more] (measured (dicts k) (apply orig n k f a b c more)))))
           #'prop/construct-propagator
           (fn
             ([a b c] (make a b c))
             ([a b c d] (make a b c d))
             ([a b c d e]
              (let [install (make a b c d e)
                    slot (if (= (kind b) :compound-object/slot-sync) (bucket "install-slot-sync") 1)]
                (fn [g] (measured slot (install g)))))))))

(defn reset-counts []
  (Arrays/fill ^"[J" inclusive (long 0))
  (Arrays/fill ^"[J" calls (long 0))
  (Arrays/fill ^"[J" totals (long 0)))

(require '[clojure.java.io] '[clojure.java.shell] '[search.adapter :as s])
(def cursor (s/cursor (s/prepare) (if chain?
                                    (slurp (clojure.java.io/resource "examples/hypotheses.lain"))
                                    "(let-cell [x] (domain x (list 1 2 3 4)) (require (= x 4)) (solve ddb x))")))
(def expected (if chain? '[[plus-ten triple minus-four]] [[4]]))
(def total-steps (if chain? 178 50))
(defn search []
  (loop [c cursor i 0]
    (if (= :running (get-in c [:machine :status]))
      (do (assert (< i total-steps)) (recur (s/step c) (inc i)))
      (do (assert (= total-steps i)) (assert (= expected (get-in c [:machine :done :answers]))) c))))
(defn trace []
  (reset-counts)
  (let [t (allocated) r (search) cost (- (allocated) t)]
    (aset ^"[J" totals 0 (+ cost (aget ^"[J" totals 0)))
    (assert (= cost (reduce + totals)))
    [cost (vec calls) (vec totals) (vec inclusive)]))
(defn git-output [& args]
  (let [{:keys [exit out]} (apply clojure.java.shell/sh "git" args)]
    (when-not (zero? exit) (throw (ex-info "Could not identify source revision" {:args args})))
    (clojure.string/trim out)))
(defn bounds [xs] [(apply min xs) (apply max xs)])
(try
  (dotimes [_ 6] (search))
  (let [plain (vec (repeatedly 5 #(first (trace))))
        data (with-redefs-fn (hooks) (fn [] (dotimes [_ 3] (trace)) (vec (repeatedly 7 trace))))
        [cost counts exclusive incs] (nth (sort-by first data) 3)
        names (concat labels (map key (sort-by val buckets)))
        rows (map-indexed (fn [i name]
                            {:name name :calls (counts i) :range (bounds (map #(get-in % [1 i]) data))
                             :bytes (exclusive i) :inclusive (incs i)}) names)]
    (assert (= cost (reduce + (map :bytes rows))))
    (assert (some #(and (.startsWith ^String (:name %) "graph/") (pos? (:calls %))) rows))
    (let [driver (-> (clojure.java.io/resource "search/adapter.clj") .toURI clojure.java.io/file .getParentFile .getParent)]
      (prn {:revision (git-output "rev-parse" "HEAD")
            :dirty (boolean (seq (git-output "status" "--porcelain")))
            :driver (git-output "-C" driver "rev-parse" "HEAD")
            :driver-dirty (boolean (seq (git-output "-C" driver "status" "--porcelain" "--" ".")))
            :java (System/getProperty "java.version")
            :domain (if chain? :hypotheses [1 2 3 4]) :steps total-steps :answers expected
            :plain plain :traced cost :rows (vec (sort-by :bytes > rows))})))
  (finally (shutdown-agents)))
