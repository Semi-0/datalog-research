(require '[clojure.edn :as edn] '[clojure.string :as str])
(defn check [ok] (when-not ok (throw (ex-info "Invalid search ledger" {}))))
(defn summarize [path]
  (let [{:keys [revision domain steps answers plain traced rows]} (edn/read-string (slurp path))
        graph? #(str/starts-with? (:name %) "graph/")
        same? #(contains? #{"graph/:equal" "graph/:identical"} (:name %))
        graph (filter graph? rows)
        sum (fn [k xs] (reduce + 0 (map k xs)))]
    (check (and (or (and (= domain [1 2 3 4]) (= steps 50) (= answers [[4]]))
                    (and (= domain :hypotheses) (= steps 178) (= answers '[[plus-ten triple minus-four]])))
                (= 5 (count plain)) (seq graph) (string? revision)
                (= traced (sum :bytes rows)) (pos? traced)
                (every? (fn [{:keys [calls range bytes]}]
                          (and (<= 0 (first range) calls (second range)) (nat-int? bytes))) rows)))
    (prn {:revision revision :median-plain (nth (sort plain) 2) :traced traced
          :graph-writes (sum :calls graph) :graph-bytes (sum :bytes graph)
          :unchanged (sum :calls (filter same? graph))
          :unchanged-bytes (sum :bytes (filter same? graph))})
    (println "exclusive_B calls min max operation")
    (doseq [{:keys [bytes calls range name]} (sort-by (juxt (comp - :bytes) :name) rows)
            :when (or (pos? calls) (pos? bytes))]
      (println bytes calls (first range) (second range) name))))
(check (seq *command-line-args*))
(run! summarize *command-line-args*)
