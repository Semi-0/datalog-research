;; Run with one fact file, or a matched baseline and candidate.
(require '[clojure.edn :as edn] '[clojure.java.io :as io]
         '[propagators.compiler-2.main :as m]
         '[propagators.network :as n]
         '[propagators.network-builder :as nb])
(def rules (edn/read-string (str "[" (slurp (io/file (.getParentFile (.getAbsoluteFile (io/file *file*))) "analyze.lain")) "]")))
(def seed (m/compile-source "99"))
(def graph (nb/run-propagators (:net seed) (:props seed)))
(defn analyze [rule & facts]
  (let [p (m/compile-program (conj rules (cons rule facts)) (:env seed) {:net graph})
        result (n/network-cell-strongest (nb/run-propagators (:net p) (:props p)) (:cell p))]
    (when-not (or (integer? result) (string? result))
      (throw (ex-info "Lain analysis did not settle" {:rule rule})))
    result))
(def roles [:compiler-2/closure :compiler-2/operator :compiler-2/outputs])
(defn check [ok reason] (when-not ok (throw (ex-info reason {}))))
(defn read-facts [file]
  (let [{:keys [schema boundary workload events answer revision dirty java driver driver-dirty event-count] :as data}
        (edn/read-string (slurp file))]
    (check (and (= schema 1) (= boundary :productive-flat-gur-callbacks)
                (= answer [[4]]) (string? workload) (string? revision)
                (boolean? dirty) (string? java) (vector? events)
                (string? driver) (boolean? driver-dirty) (= event-count (count events))
                (= (set roles) (set (map first events)))) "Unsupported or incomplete DDB trace")
    (doseq [[role id bytes :as row] events]
      (check (and (= 3 (count row)) (nat-int? id) (nat-int? bytes)) "Malformed callback row"))
    data))
(defn summarize [{:keys [events revision dirty]}]
  (let [groups (group-by first events)
        stats (mapv (fn [role]
                      (let [rows (groups role)
                            keys (count (set (map second rows)))]
                        (array-map :role role :calls (count rows) :keys keys
                                   :repeated (analyze 'repeated-returns (count rows) keys)
                                   :bytes (reduce + (map last rows))))) roles)
        costs (mapv :bytes stats)
        {:keys [calls keys]} (first stats)]
    (array-map :revision revision :dirty dirty :callbacks stats
               :total-bytes (apply analyze 'callback-bytes costs)
               :largest (apply analyze 'largest-cost costs)
               :next-probe (apply analyze 'investigate (conj costs calls keys)))))
(try
  (check (<= 1 (count *command-line-args*) 2) "Supply one trace or a matched pair")
  (let [[a b] (mapv read-facts *command-line-args*)
        fixture #(select-keys % [:schema :workload :boundary :java :driver :driver-dirty :answer])]
    (when b (check (not-any? #(or (:dirty %) (:driver-dirty %)) [a b]) "Pair comparison requires clean revisions"))
    (when b (check (= (fixture a) (fixture b)) "Incompatible workload, boundary, JVM or answer"))
    (let [before (summarize a)]
      (prn before)
      (when b
        (let [after (summarize b)]
          (prn after)
          (prn {:callback-bytes-saved (analyze 'saved-bytes (:total-bytes before) (:total-bytes after))})))))
  (finally (shutdown-agents)))
