(ns propagators.compiler-2.language.reader
  "Lain quotation reader; shared with L-2, with legacy comma whitespace preserved."
  (:require [l2.reader :as reader]))

(def network-marker reader/network-marker)

(defn source-forms [source]
  (reader/source-forms source {:comma-unquote? false}))
