(ns propagators.network-builder
  "Small construction helpers for immutable propagator networks."
  (:require [propagators.cells.cell :as cell]
            [propagators.helpers.task-queue :as tq]
            [propagators.graph :as graph]
            [propagators.ids :as ids]
            [propagators.network :as net]
            [propagators.propagator :as prop]))

(defn install-cell
  "Install a cell into `n`, returning the updated network."
  ([n id]
   (net/install-net n (cell/construct-cell id)))
  ([n id content strongest]
   (net/install-net n (cell/construct-cell id content strongest))))

(defn ensure-cell
  "Install an empty cell only when `id` is not already present in `n`."
  ([n id]
   (if (contains? (net/net-env n) id)
     n
     (install-cell n id)))
  ([n id name]
   (let [prepared (ensure-cell n id)
         entry (net/network-env-lookup prepared id)]
     (if (cell/cell? entry)
       (if (cell/anonymous-name? (cell/cell-name entry))
         (net/assoc-net-cell prepared id (assoc entry :name name))
         prepared)
       (throw (ex-info "Named cell declaration targets a non-cell" {:id id :name name}))))))

(defn extend-propagator-outputs
  "Add graph output edges without changing positional activation arguments.

  Existing cells keep their values. The entire boundary is validated before
  missing cells are declared; repeated additions are an immutable no-op."
  [network propagator-id output-ids]
  (let [outputs (vec output-ids)
        entries (net/net-env network)]
    (if (and (prop/prop? (get entries propagator-id))
             (every? ids/node-id? outputs)
             (every? (fn [id]
                       (if (contains? entries id)
                         (cell/cell? (get entries id))
                         true))
                     outputs))
      (let [prepared (reduce ensure-cell network outputs)
            updated (reduce (fn [g output]
                              (graph/link-edge g propagator-id output))
                            (net/net-graph prepared)
                            outputs)]
        (net/net-with-graph prepared updated))
      (throw (ex-info "Invalid propagator output extension"
                      {:propagator-id propagator-id :outputs outputs})))))

(defn copy-cell
  "Install `id` in `n` with the strongest value from `source-net`."
  [n source-net id]
  (let [strongest (cell/cell-strongest (net/network-env-lookup source-net id))]
    (install-cell n id strongest strongest)))

(defn install-cells
  "Install empty cells for every id into a fresh network."
  [ids]
  (reduce install-cell net/empty-net ids))

(defn seed-cell
  "Set `id` to a cell whose content and strongest value are both `v`."
  [n id v]
  (net/assoc-net-cell n id (cell/cell (cell/cell-name (net/network-env-lookup n id)) v v)))

(defn install-propagator
  "Install a propagator with `installer`, returning `[prop-id updated-network]`."
  [n installer]
  (installer n))

(def ^:private run-network (delay (requiring-resolve 'propagators.runner/run-network)))
(def ^:private completed-network (delay (requiring-resolve 'propagators.runner/completed-network)))

(defn run-propagators
  "Run propagators by id on `n`."
  [n prop-ids]
  (@completed-network (@run-network prop-ids n)))

(defn install-propagator!
  "Install a propagator and enqueue it, returning `[updated-network updated-tasks]`."
  [n tasks installer]
  (let [[prop-id n'] (install-propagator n installer)]
    [n' (tq/enqueue tasks prop-id)]))

(defn neighbor-propagator-ids
  "Propagator ids adjacent to cell `id` in `n`."
  [n id]
  (when-let [node (get (net/net-graph n) id)]
    (filter #(prop/prop? (get (net/net-env n) %))
            (into (vec (:inputs node)) (:outputs node)))))

(defn seed-cell!
  "Seed a cell and enqueue neighboring propagators, returning `[updated-network updated-tasks]`."
  [n tasks id v]
  (let [n' (seed-cell n id v)]
    [n' (tq/enqueue-all tasks (neighbor-propagator-ids n' id))]))

(defn add-named-cell
  "Install a named cell under dict key `k` with content and strongest `v`."
  [n k v]
  (let [id (ids/new-node-id)
        n' (install-cell n id v v)]
    (net/assoc-net-dict-entry n' k id)))

(defn named-cell-net
  "Build a fresh network from `[dict-key value]` pairs."
  [named-values]
  (reduce
   (fn [n [k v]]
     (add-named-cell n k v))
   net/empty-net
   named-values))
