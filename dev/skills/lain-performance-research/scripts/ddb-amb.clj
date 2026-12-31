;; Exercise the existing three-port AMB solver on the very same closed
;; fixtures. Only the harness knows that the two source orders correspond.
(require '[benchmarks.cases :as cases]
         '[examples.lain.amb.enumeration-data :as data]
         '[examples.lain.amb.repair-enumeration :as repair]
         '[examples.lain.amb.learning-checkpoint-benchmark :as bench]
         '[examples.lain.amb.solver-lain :as solver])

(defn transport [question choices rows]
  (let [ports (:sources question) remap (zipmap (map :cell choices) ports)]
    (assert (= 3 (count remap) (count ports)))
    (assert (every? #(= (:domain question) (:values %)) choices))
    (assert (every? (comp empty? :context) rows))
    (into #{} (for [row rows]
                (update row :literals #(into #{} (map (fn [[source i]] [(remap source) i])) %))))))

(require '[propagators.experimental.amb.policy :as policy]
         '[propagators.experimental.amb.contracts :as contracts]
         '[propagators.experimental.amb.learning :as learning])

;; A one-port repair can be blocked even though two changes admit a
;; candidate. Look ahead only in that case. Issue one ordinary withdrawal,
;; then let the existing protocol recheck the second move after propagation.
(defn two-port [records knowledge context conflicts]
  (let [participants (set (map first (mapcat :literals conflicts)))
        moves (for [{:keys [source index domain timestamp]} records
                    :when (participants source)
                    i (range (count domain)) :when (not= index i)]
                {:target source :expected-timestamp timestamp :next-index i})
        values (into {} (contracts/assignment records))]
    (first (for [x moves y moves :when (not= (:target x) (:target y))
                 :let [next-values (assoc values (:target x) (:next-index x) (:target y) (:next-index y))]
                 :when (not (learning/blocked? knowledge (set next-values) context))]
             (assoc x :action :withdraw :reason (set conflicts))))))

(defn run-paired [built]
  (let [decide policy/decide
        stuck (volatile! 0)
        advance (fn [records knowledge previous context]
                  (try (decide records knowledge previous context)
                       (catch clojure.lang.ExceptionInfo e
                         (if-let [xs (:conflicts (ex-data e))]
                           (let [move (two-port records knowledge context xs)]
                             (when (or (nil? move) (> (vswap! stuck inc) 16)) (throw e))
                             move)
                           (throw e)))))]
    (with-redefs [policy/decide advance]
      (let [result (repair/run built)]
        (assoc result :stuck @stuck)))))

(fn [fixture choices rules]
  (let [compiled (solver/compile-source (bench/program (:expr fixture) (cases/domain fixture)))
        question (bench/question-of (:network (solver/prepare compiled)))
        built (repair/extend-question question)
        expected (cases/oracle fixture)
        known (transport question choices rules)]
    (assert (bench/sound-nogoods? question known expected))
    (doseq [[tag table] [[:stock #{}] [:single (set (filter #(= 1 (count (:literals %))) known))] [:all known]]]
      (let [arm (if (seq table) (update built :network data/seed-snapshot (get-in built [:enumeration-cells :logical]) table) built)
            result (if (= tag :all) (run-paired arm) (repair/run arm))]
        (assert (= :completed (:status result)))
        (assert (= expected (:answers result)))
        (assert (bench/sound-nogoods? question (:logical-nogoods result) expected))
        (prn :repair (:case fixture) tag :seed (count table) :answers (count expected) :two-port (:stuck result 0))))))
