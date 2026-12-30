(ns propagators.compiler-2.model.env.topology
  (:require [propagators.cells.value :as value]
            [propagators.compiler-2.model.env.binding :as binding]
            [propagators.compiler-2.model.env.index :as index]
            [propagators.ids :as ids]
            [propagators.install :as i]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.network-patch :as patch]
            [propagators.propagator :as prop]))

(defn- declared-prop-ids [effects]
  (->> effects
       (tree-seq sequential? seq)
       (filter #(= :network/declare-propagator (:op %)))
       (mapv :id)))

(defn- commit [ctx]
  (let [{:keys [effects messages]} (i/result ctx)
        network (reduce (fn [current declaration]
                          (second (patch/apply-root-patch declaration current)))
                        (:net ctx)
                        (concat effects messages))]
    [(declared-prop-ids effects) network]))

(defn- p:extend-chain [chain-id scope-id out-id]
  ((prop/primitive-propagator
    :lexical-access/extend-chain
    (fn [chain scope]
      (if (or (value/unusable? chain) (value/unusable? scope))
        value/nothing
        (conj (vec chain) scope))))
   chain-id scope-id out-id))

(defn- p:inc-depth [depth-id out-id]
  ((prop/primitive-propagator
    :lexical-access/inc-depth
    (fn [depth]
      (if (value/unusable? depth) value/nothing (inc depth))))
   depth-id out-id))

(defn- frame [parent env-id local-names]
  (let [key (if parent [:compiler-2 :sub-env parent env-id] [:compiler-2 :root-env env-id])
        scope (binding/stable-node-id key :scope)
        chain (binding/stable-node-id key (if parent :child-chain :chain))
        depth (binding/stable-node-id key (if parent :child-depth :depth))
        names (binding/stable-node-id key :local-bindings)
        label [(if parent :env/child :env/root) env-id]]
    (fn [network]
      (let [ctx (-> (i/context (nb/ensure-cell network env-id) key)
                    (i/slot binding/env-scope-key scope env-id)
                    (i/slot binding/env-local-bindings-key names env-id)
                    (i/slot binding/env-scope-chain-key chain env-id)
                    (i/slot binding/env-depth-key depth env-id)
                    (i/tell scope label)
                    (i/tell names (set local-names)))
            [props installed]
            (commit
             (if parent
               ;; Share live cells only. Late or external frames still need slot readers.
               (let [{:scope/keys [chain-id depth-id]}
                     (get-in (net/network-dict-entry network index/lexical-topology-key)
                             [:frames parent])
                     direct? (and chain-id depth-id)
                     pc (if direct? chain-id (binding/stable-node-id key :parent-chain))
                     pd (if direct? depth-id (binding/stable-node-id key :parent-depth))]
                 (-> ctx
                     (i/slot binding/env-parent-key parent env-id)
                     (cond-> (not direct?) (i/slot binding/env-scope-chain-key pc parent)
                             (not direct?) (i/slot binding/env-depth-key pd parent))
                     (i/install :chain-extend p:extend-chain pc scope chain)
                     (i/install :depth-inc p:inc-depth pd depth)))
               (-> ctx (i/tell chain [label]) (i/tell depth 0))))]
        [props (index/declare-frame-addresses installed env-id scope chain parent depth)]))))

(defn p:scope-frame
  ([parent child] (frame parent child #{}))
  ([parent child local-names] (frame parent child local-names)))

(defn p:root-frame
  ([env-id] (frame nil env-id #{}))
  ([env-id local-names] (frame nil env-id local-names)))

(defn p:declare-canonical-local [sym env-id binding-id]
  (let [key [:compiler-2 :canonical-local env-id sym binding-id]
        slot-id (binding/stable-node-id key :slot)
        descriptor-id (binding/stable-node-id key :descriptor)]
    (fn [network]
      (let [[props installed]
            (-> (i/context network key)
                (i/slot sym slot-id env-id)
                (i/tell descriptor-id (binding/cell-binding binding-id))
                (i/slot binding/binding-value-key descriptor-id slot-id)
                commit)]
        [props (index/declare-binding-address installed env-id sym binding-id)]))))

(defn p:reserve-canonical-local
  ([sym env-id binding-id]
   (p:reserve-canonical-local sym env-id binding-id nil))
  ([sym env-id binding-id owner]
   (fn [network]
     (let [[props declared]
           ((p:declare-canonical-local sym env-id binding-id) network)]
       [props (index/reserve-binding-address declared env-id sym
                                             binding-id owner)]))))

(defn- declared-binding-id [env-id sym candidate]
  (or (binding/binding-id candidate)
      (binding/stable-node-id :declared-binding env-id sym)))

(defn declare-bindings [network env-id bindings]
  (when-not (ids/node-id? env-id)
    (throw (ex-info "Compiler environment must be a live environment cell"
                    {:environment env-id})))
  (reduce
   (fn [{:keys [net props] :as result} [sym candidate]]
     (let [id (declared-binding-id env-id sym candidate)
           net (if (binding/binding-id candidate)
                 (nb/ensure-cell net id)
                 (nb/seed-cell (nb/ensure-cell net id) id candidate))
           [new-props net] ((p:declare-canonical-local sym env-id id) net)]
       (assoc result :net net :props (into props new-props))))
   {:net (nb/ensure-cell network env-id) :env env-id :props []}
   bindings))

(defn declare-root [network env-id bindings]
  (let [bindings (vec bindings)
        [scope-props scoped]
        ((p:root-frame env-id (set (map first bindings))) network)
        declared (declare-bindings scoped env-id bindings)]
    {:net (:net declared) :env env-id
     :props (into (vec scope-props) (:props declared))}))

(defn declare-child [network parent-id child-id bindings]
  (when-not (and (ids/node-id? parent-id) (ids/node-id? child-id))
    (throw (ex-info "Child environments require live environment cells"
                    {:parent parent-id :child child-id})))
  (let [bindings (vec bindings)
        [scope-props scoped]
        ((p:scope-frame parent-id child-id (set (map first bindings))) network)
        declared (declare-bindings scoped child-id bindings)]
    {:net (:net declared) :env child-id
     :props (into (vec scope-props) (:props declared))}))
