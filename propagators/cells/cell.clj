(ns propagators.cells.cell
  (:require [propagators.cells.value :as value]
            [propagators.graph :as graph]
            [propagators.ids :as ids]))

(defrecord Cell [name content strongest])

(defn cell?
  [x]
  (and (map? x)
       (contains? x :content)
       (contains? x :strongest)))

(defn cell
  ([content strongest]
   (cell :cell/anonymous content strongest))
  ([name content strongest]
   (->Cell name content strongest)))

(def make-cell cell)

(defn cell-name [c]
  (or (:name c) :cell/anonymous))

(defn anonymous-name? [name]
  (or (nil? name) (= :cell/anonymous name) (ids/node-id? name)))

(defn cell-content [c]
  (:content c))

(defn cell-strongest
  "Strongest slot of a cell."
  [c]
  (:strongest c))

;; network requires cell. Delay the Vars, leaving their current roots live.
(def ^:private as-net (delay (requiring-resolve 'propagators.network/as-net)))
(def ^:private assoc-node (delay (requiring-resolve 'propagators.network/assoc-net-node)))
(def ^:private assoc-cell (delay (requiring-resolve 'propagators.network/assoc-net-cell)))

(defn construct-cell
  ([] (construct-cell (ids/new-node-id)))
  ([id] (construct-cell id id value/nothing value/nothing))
  ([id content strongest] (construct-cell id id content strongest))
  ([id name content strongest]
   (fn [arg]
     (let [n (@assoc-node (@as-net arg) id (graph/blank-node))]
       [id (@assoc-cell n id (cell name content strongest))]))))
