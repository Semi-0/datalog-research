(require '[graph.lain-editor.runtime.session :as editor]
         '[propagators.compiler-2.model.env :as env]
         '[propagators.compiler-2.compiler.basis :as basis]
         '[propagators.compiler-2.runtime :as runtime]
         '[propagators.network :as net]
         '[propagators.runner :as runner]
         '[propagators.cell-evaluator :as cell]
         '[propagators.message :refer [message]]
         '[propagators.helpers.task-queue :as q]
         '[examples.lain.amb.worker-driver :as workers]
         '[propagators.runtime.project :as project]
         '[propagators.runtime.session.file-loader :as loader]
         '[propagators.runtime :as alpha]
         '[propagators.compiler.compiler.basis :as ab]
         '[propagators.compiler.model.env :as aenv]
         '[propagators.infra.network :as anet]
         '[propagators.infra.datastructures.event :as event])
(def dir "propagators/doc/concurrent-runner/")
(defn lookup [s sym] (env/resolve-binding-id (:program/net s) (:program/env s) sym))
(defn setup [s x]
  (let [[tasks network] (cell/evaluate (message (lookup s 'reading) x) (:program/net s))]
    {:tasks tasks :network network :output (lookup s 'total)}))
(defn work? [s] (not (q/queue-empty? (:tasks s))))
(defn ready? [s] (boolean (seq (:results s))))
(defn result [s] (net/network-cell-strongest (:network s) (:output s)))
(defn activate [pool s width]
  (assert (and (work? s) (not (ready? s)) (<= 1 width 2)))
  (let [n (:network s)
        ids (vec (take width (:task-queue/q (:tasks s))))
        gate (java.util.concurrent.CountDownLatch. (count ids))
        run (fn [id]
              (.countDown gate)
              (assert (.await gate 5 java.util.concurrent.TimeUnit/SECONDS))
              (runner/evaluate-propagator id n
                {:success (fn [result _] result) :fail #(throw %)}))]
    (assoc s :tasks (nth (iterate #(second (q/pop-task %)) (:tasks s)) (count ids))
             :results (workers/dispatch pool ids run))))
(defn publish [s]
  (runner/evaluate-patches (first (:results s)) (:network s)
    {:success (fn [tasks n]
                (assoc s :tasks (q/merge-queues (:tasks s) tasks)
                         :network n :results (vec (rest (:results s)))))
     :fail #(throw %)}))
(defn bundle [mk primitive pool source]
  (mk {:id :lab/runner :effects []
       :bindings (mapv (fn [[sym f]] [sym (primitive f)])
                       [['runner:start #(setup source %)]
                        ['runner:result result]
                        ['runner:has-work? work?] ['runner:has-result? ready?]
                        ['runner:activate (partial activate pool)] ['runner:publish publish]])}))
(defn read-source [name] (slurp (str dir name ".lain")))
(defn read-state [session]
  (let [{n :program/net frame :program/env} @session
        ref (aenv/resolve-binding-id n frame 'state)
        facts (event/active-facts (anet/network-cell-content n ref))]
    (assert (= 1 (count facts)))
    (event/event-value (first facts))))
(defn check [reference s]
  (assert (not (or (ready? s) (work? s))))
  (assert (= 10 (result s)))
  (assert (= reference (:network s))))
(defn test-run [owner pool]
  (let [source @owner
        {:keys [tasks network]} (setup source 3)
        reference (runner/completed-network (runner/run-network tasks network))]
    (runtime/install-session-extension! owner (bundle runtime/extension-bundle basis/primitive-operator pool source) {})
    (doseq [f ["advance" "drain"]] (editor/load-checked! owner (read-source f)))
    (let [read-value #(net/network-cell-strongest (:program/net @owner) (lookup @owner %))]
      (check reference (read-value 'finished))
      (assert (= 10 (read-value 'answer)))
      (println "Editor answer" (read-value 'answer)))
    (let [controller (project/open-project {})]
      (try
        (alpha/install-session-extension! controller (bundle alpha/extension-bundle ab/primitive-operator pool source) {})
        (doseq [f ["advance" "controller"]] (loader/load-source! controller (read-source f)))
        (let [send-step #(loader/load-source! controller (str "(ttms:send incoming " % " advance)"))]
          (loop [i 1 batches 0]
            (let [s (read-state controller)]
              (if (or (work? s) (ready? s))
                (do
                  (assert (< i 100) "Test budget exhausted")
                  (send-step i)
                  (let [after (read-state controller)]
                    (when (= i 1)
                      (assert (= 2 (count (:results after))))
                      (send-step i)
                      (assert (= after (read-state controller)))))
                  (recur (inc i) (if (ready? s) batches (inc batches))))
                (do
                  (check reference s)
                  (send-step i)
                  (assert (= s (read-state controller)))
                  (println "TTMS answer" (result s) "steps" (dec i) "batches" batches))))))
        (finally (project/close! controller))))))
(let [pane (editor/prepare (read-source "work") []) pool (workers/pool 2)]
  (try (test-run (:session pane) pool)
       (finally (workers/close! pool) (editor/close-session! (:session pane)) (shutdown-agents))))
