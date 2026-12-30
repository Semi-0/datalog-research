(ns propagators.ids
  "Sortable, decentralized node ids (RFC-9562 UUID v7)."
  (:require [clj-uuid :as uuid]))

(defrecord NodeId [uuid])

(defn node-id?
  [x]
  (and (map? x)
       (contains? x :uuid)
       (instance? java.util.UUID (:uuid x))))

(defn unwrap-node-id
  "UUID from node id value."
  [id]
  (when (node-id? id)
    (:uuid id)))

(defn new-node-id
  "New time-ordered node id."
  []
  (->NodeId (uuid/v7nc)))

(defn new-node-id-secure
  "Cryptographically random node id."
  []
  (->NodeId (uuid/v7)))

(defn node-instant
  [id]
  (uuid/get-instant (unwrap-node-id id)))

(defn- append-part [^StringBuilder out x]
  (cond
    (or (keyword? x) (instance? Long x) (and (symbol? x) (nil? (meta x))))
    (.append out ^Object x)

    (and (instance? NodeId x) (= 1 (count x)) (nil? (meta x)) (instance? java.util.UUID (:uuid x)))
    (doto out (.append "#propagators.ids.NodeId{:uuid #uuid \"") (.append ^Object (:uuid x)) (.append "\"}"))

    (and (or (instance? clojure.lang.PersistentVector x) (instance? clojure.lang.ArraySeq x))
         (nil? (meta x)))
    (let [v (vector? x)]
      (.append out (if v "[" "("))
      (when (reduce (fn [prev part]
                      (when (identical? prev out) (.append out " "))
                      (or (append-part out part) (reduced false)))
                    ::first x)
        (.append out (if v "]" ")"))))))

(defn derived-id
  "Keep the original pr-str UUID encoding. Avoid the general record printer for plain structural keys."
  [key]
  (let [out (StringBuilder. 128)
        text (if (and (nil? *print-length*) (nil? *print-level*) (not *print-dup*)
                      (not *print-meta*) *print-namespace-maps* (append-part out key))
               (.toString out)
               (pr-str key))]
    (->NodeId (java.util.UUID/nameUUIDFromBytes (.getBytes ^String text "UTF-8")))))
