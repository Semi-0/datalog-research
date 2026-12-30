(ns propagators.compiler-2.model.env.access
  (:require [propagators.datastructures.compound-object :as obj]
            [propagators.datastructures.compound-object.network-slot :as nslt]
            [propagators.cells.value :as value]
            [propagators.compiler-2.model.env.binding :as binding]
            [propagators.compiler-2.model.env.index :as index]
            [propagators.core :as core]
            [propagators.gur :as gur]
            [propagators.ids :as ids]
            [propagators.install :as i]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.propagator :as prop]
            [propagators.runner :as runner]
            [propagators.stdlib.prop :as stdlib-prop]))

(defn- listen [network owner slot target]
  (let [id (binding/stable-node-id :lexical-slot owner slot target)]
    (if-let [source (obj/existing-slot-cell-id network slot owner)]
      (gur/declare-prop id [:lexical-access/slot slot] [source] [target] stdlib-prop/forward-activation)
      (gur/declare-prop id [:lexical-access/watch slot] [owner target] [target owner]
                        (nslt/network-slot-activation slot target owner)))))

(defn- follow [network sym frame out seen]
  (when (seen frame) (throw (ex-info "Cyclic lexical environment" {:frame frame})))
  (let [owner (index/owner network frame)
        key [:lexical-access frame sym out]
        meta-id (binding/stable-node-id key :meta)
        activate
        (fn [_ _ g]
          (let [{:keys [parent-id locals]} (net/network-cell-strongest g meta-id)]
            (cond
              (or (contains? locals sym) (index/local-binding-id g frame sym))
              {:effects [(listen g owner [frame sym] out)]}
              parent-id {:effects (follow g sym parent-id out (conj seen frame))}
              :else [])))]
    [(gur/declare-cell meta-id)
     (listen network owner [frame binding/frame-key] meta-id)
     (gur/declare-prop (binding/stable-node-id key :next) [:lexical-access/route sym]
                       [meta-id] [] activate)]))

(defn p:lexical-access-local-first [sym env-id out-id]
  (fn [network]
    (let [g (reduce nb/ensure-cell network [env-id out-id])
          effects (follow g sym env-id out-id #{})
          [_ installed] (core/eval-activation-result {:effects effects} g)]
      [(mapv :id (filter #(= :network/declare-propagator (:op %)) effects)) installed])))

(defn p:binding-value [binding-answer-id value-answer-id]
  (let [key [:compiler-2 :binding-value binding-answer-id value-answer-id]
        activate
        (fn [_ _ network]
          (if-let [bound-id (some-> (net/network-cell-strongest
                                     network binding-answer-id)
                                    binding/binding-id)]
            {:effects (-> (i/context network [key bound-id])
                          (i/install :binding-value stdlib-prop/id
                                     bound-id value-answer-id)
                          i/effects)}
            []))]
    (fn [network]
      (let [network (reduce nb/ensure-cell network
                            [binding-answer-id value-answer-id])
            [prop-id installed]
            ((prop/construct-propagator
              (binding/stable-node-id key :prop)
              :lexical-access/binding-value
              activate [binding-answer-id] [])
             network)]
        [[prop-id] installed]))))

(defn resolve-binding [network environment-id sym]
  (when-not (ids/node-id? environment-id)
    (throw (ex-info "Compiler environment must be a live environment cell"
                    {:environment environment-id})))
  (if-let [id (index/lexical-binding-id network sym environment-id)]
    (binding/cell-binding id)
    (let [answer-id (binding/stable-node-id :resolve-binding environment-id sym)
          [props installed]
          ((p:lexical-access-local-first sym environment-id answer-id)
           (nb/ensure-cell network answer-id))
          settled (runner/completed-network
                   (runner/run-network props installed))
          answer (net/network-cell-strongest settled answer-id)]
      (when-not (value/unusable? answer) answer))))

(defn resolve-binding-id [network environment-id sym]
  (or (index/lexical-binding-id network sym environment-id)
      (some-> (resolve-binding network environment-id sym)
              binding/binding-id)))
