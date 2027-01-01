(require '[benchmarks.cases :as cases]
         '[examples.lain.amb.repair-enumeration :as repair]
         '[examples.lain.amb.learning-checkpoint-benchmark :as bench]
         '[examples.lain.amb.solver-lain :as solver])
(def fixtures (conj cases/cases
                    {:case :slice :n 3 :expr "(= a 3)" :valid? (fn [a _ _] (= a 3))}
                    {:case :transfer :n 3 :expr "(= b (* b c))" :valid? (fn [_ b c] (= b (* b c)))}))
(def ^com.sun.management.ThreadMXBean clock (java.lang.management.ManagementFactory/getThreadMXBean))
(try
  (doseq [i (range 12) f (if (odd? i) (reverse fixtures) fixtures)]
    (let [domain (java.util.ArrayList. (cases/domain f))
          _ (java.util.Collections/shuffle domain (java.util.Random. (hash [i (:case f)])))
          src (bench/program (:expr f) domain)
          q (bench/question-of (:network (solver/prepare (solver/compile-source src))))
          built (repair/extend-question q)
          gold (cases/oracle f)
          t (.getCurrentThreadCpuTime clock) a (.getCurrentThreadAllocatedBytes clock)
          out (repair/run built)
          cpu (- (.getCurrentThreadCpuTime clock) t)
          bytes (- (.getCurrentThreadAllocatedBytes clock) a)]
      (assert (= (:domain q) (vec domain)))
      (assert (and (= :completed (:status out)) (= gold (:answers out))
                   (bench/sound-nogoods? q (:logical-nogoods out) gold)))
      (prn [(:case f) i bytes cpu (count (:logical-nogoods out)) (vec domain)])
      (flush)))
  (finally (shutdown-agents)))
