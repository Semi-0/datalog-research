(ns propagators.network-patch
  "Generic immutable-Net declaration patches.

  Patch construction is separate from scheduling. Applying a declaration
  returns tasks plus the updated Net."
  (:require [propagators.cell-evaluator :as cell-evaluator]
            [propagators.graph :as graph]
            [propagators.helpers.task-queue :as tq]
            [propagators.message :as message]
            [propagators.network :as net]
            [propagators.network-builder :as nb]
            [propagators.observer :as observer]
            [propagators.propagator :as prop]
            [propagators.relationship :as relationship]))

(def name-bindings-key [:network :name-bindings])

(defn declare-cell
  ([id] {:op :network/declare-cell :id id})
  ([id name] {:op :network/declare-cell :id id :name name}))

(defn declare-propagator
  ([id inputs outputs activate]
   (declare-propagator id :propagator/anonymous inputs outputs activate))
  ([id name inputs outputs activate]
   {:op :network/declare-propagator
    :id id
    :name name
    :inputs (vec inputs)
    :outputs (vec outputs)
     :activate activate}))

(defn declare-observer [id name sample]
  {:op :network/declare-observer :id id :name name :sample sample})

(defn bind-name [scope name id]
  {:op :network/bind-name
   :scope scope
   :name name
   :id id})

(defn extend-propagator-outputs [propagator-id output-ids]
  {:op :network/extend-propagator-outputs
   :id propagator-id
   :outputs (vec output-ids)})

(defn network-declaration?
  [patch]
  (contains? #{:network/declare-cell
                :network/declare-propagator
                :network/declare-observer
               :network/extend-propagator-outputs
               :network/bind-name :network/watch-bindings}
             (:op patch)))

(defn declaration-patch?
  [_emitter patch _network]
  (network-declaration? patch))

(defn- relate-introduced
  [network emitter introduced]
  (if (nil? emitter)
    network
    (reduce
     (fn [current id]
       (net/update-net-relationship
        current
        relationship/relate
        emitter
        (relationship/node-key [:outer] id)))
     network
     introduced)))

(defn- apply-output-extension [emitter declaration network]
  (let [outputs (:outputs declaration)
        introduced (filterv #(not (contains? (net/net-env network) %)) outputs)
        extended (nb/extend-propagator-outputs network (:id declaration) outputs)]
    [tq/empty-queue (relate-introduced extended emitter introduced)]))

(defn apply-declaration-patch
  [emitter declaration network]
  (case (:op declaration)
    :network/declare-observer
    (let [[_ installed] ((observer/construct-observer
                          (:id declaration) (:name declaration) (:sample declaration)) network)]
      [tq/empty-queue installed])

    :network/extend-propagator-outputs
    (apply-output-extension emitter declaration network)

    :network/declare-cell
    (let [id (:id declaration)
          new? (not (contains? (net/net-env network) id))
          installed (if (contains? declaration :name)
                       (nb/ensure-cell network id (:name declaration))
                       (nb/ensure-cell network id))]
      [tq/empty-queue
       (relate-introduced installed emitter (if new? [id] []))])

    :network/declare-propagator
    (let [{:keys [id name inputs outputs activate]} declaration
          already? (contains? (net/net-env network) id)
          boundary-ids (vec (distinct (concat inputs outputs)))
          missing-boundary-ids
          (filterv #(not (contains? (net/net-env network) %))
                   boundary-ids)
          prepared (reduce nb/ensure-cell
                           network
                           boundary-ids)
          [_ installed]
          (if already?
            [id prepared]
            (nb/install-propagator
             prepared
             (prop/construct-propagator
              id name activate inputs outputs)))]
      [(if already? tq/empty-queue (tq/enqueue tq/empty-queue id))
       (relate-introduced
        installed
        emitter
        (cond-> missing-boundary-ids
          (not already?) (conj id)))])

    :network/watch-bindings
    ;; The requesting propagator reads these cells without changing its positional arguments.
    (let [scope (:scope declaration)
          watcher (or (second emitter)
                      (throw (ex-info "binding watch requires an emitter" declaration)))
          sources (vals (get (net/network-dict-entry network name-bindings-key) scope))]
      [tq/empty-queue
       (-> network
           (net/update-net-dict-entry ::watchers update scope (fnil conj #{}) watcher)
           (net/net-with-graph (reduce #(graph/link-edge %1 %2 watcher)
                                       (net/net-graph network) sources)))])

    :network/bind-name
    (let [{:keys [scope name id]} declaration
          watchers (get (net/network-dict-entry network ::watchers) scope)]
      (if (and (seq watchers)
               (= id (get-in (net/network-dict-entry network name-bindings-key) [scope name])))
        [tq/empty-queue network]
        [(tq/enqueue-all tq/empty-queue watchers)
         (net/update-net-dict-entry network name-bindings-key assoc-in [scope name] id)]))

    (throw (ex-info "unknown network declaration patch"
                    {:patch declaration}))))

(defn cell-patch?
  [_emitter patch _network]
  (message/message? patch))

(defn apply-cell-patch
  [_emitter cell-message network]
  (cell-evaluator/evaluate cell-message network))

(defn reject-patch
  [_emitter unknown-patch _network]
  (throw (ex-info "unknown network patch" {:patch unknown-patch})))

(defn apply-root-patch [patch network]
  (cond
    (network-declaration? patch) (apply-declaration-patch nil patch network)
    (message/message? patch) (apply-cell-patch nil patch network)
    :else (throw (ex-info "unknown root network patch" {:patch patch}))))

(defn normalize-activation-return
  [ret]
  (cond
    (nil? ret)
    {:messages [] :effects []}

    (and (map? ret)
         (or (contains? ret :messages)
             (contains? ret :effects)))
    {:messages (vec (:messages ret))
     :effects (vec (:effects ret))}

    (network-declaration? ret)
    {:messages [] :effects [ret]}

    (message/message? ret)
    {:messages [ret] :effects []}

    (and (map? ret) (contains? ret :op))
    {:messages [] :effects [ret]}

    (sequential? ret)
    (reduce
     (fn [acc value]
       (let [{:keys [messages effects]}
             (normalize-activation-return value)]
         (-> acc
             (update :messages into messages)
             (update :effects into effects))))
     {:messages [] :effects []}
     ret)

    :else
    (throw (ex-info "unknown activation return" {:return ret}))))
