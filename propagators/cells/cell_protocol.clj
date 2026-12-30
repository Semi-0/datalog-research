(ns propagators.cells.cell-protocol
  "Fallback partial-information handlers for dependency and opt-in intensity.
  Semantic domains dispatch once through cells.merge before reaching this layer."
  (:require [propagators.cells.value :as value]
            [propagators.datastructures.dependency :as dependency]
            [propagators.datastructures.intensity :as intensity]
            [propagators.network-cache :as cache]))

(def empty-content ::empty-content)
(def ^:private handled-key ::handled?)
(def ^:private handled-value-key ::value)

(defn- handled [v] {handled-key true handled-value-key v})
(defn handled? [v] (and (map? v) (true? (get v handled-key))))
(defn handled-value [v] (get v handled-value-key))
(defn empty-content? [v] (= empty-content v))

(defn- direct-dependency-merge [content update]
  (when (and (or (empty-content? content)
                 (value/nothing? content)
                 (dependency/dependency-content? content))
             (dependency/dependency-value? update))
    (cache/stat! :cell-protocol/direct-dependency-merge)
    (handled
     (dependency/merge-content
      (if (or (empty-content? content) (value/nothing? content)) value/nothing content)
      update))))

(defn- direct-dependency-strongest [content]
  (when (dependency/dependency-content? content)
    (cache/stat! :cell-protocol/direct-dependency-strongest)
    (handled (dependency/strongest-value content))))

(defn- direct-intensity-merge [content update]
  (when (and (or (empty-content? content)
                 (value/nothing? content)
                 (intensity/intensity-content? content))
             (intensity/intensity-value? update))
    (cache/stat! :cell-protocol/direct-intensity-merge)
    (handled
     (intensity/merge-content
      (if (or (empty-content? content) (value/nothing? content)) value/nothing content)
      update))))

(defn- direct-intensity-strongest [content]
  (when (intensity/intensity-content? content)
    (cache/stat! :cell-protocol/direct-intensity-strongest)
    (handled (intensity/strongest-value content))))

(defn try-cell-merge
  "Try fallback partial-information handlers. Semantic domains are owned by cells.merge."
  [network content update]
  (or (direct-dependency-merge content update)
      (when (intensity/installed? network)
        (direct-intensity-merge content update))))

(defn try-cell-strongest [network content]
  (or (direct-dependency-strongest content)
      (when (intensity/installed? network)
        (direct-intensity-strongest content))))
