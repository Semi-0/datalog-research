(ns propagators.derived-id-test
  (:require [clojure.test :refer [deftest is]]
            [propagators.ids :as ids])
  (:import [java.nio.charset StandardCharsets]
           [java.util UUID]))

(defn- expected-id [key]
  (ids/->NodeId (UUID/nameUUIDFromBytes (.getBytes (pr-str key) StandardCharsets/UTF_8))))

(deftest derived-identities-match-the-original-byte-encoding
  (let [p (ids/->NodeId (UUID/fromString "3fe41f6a-9665-4196-9561-ac66fdb73ea6"))
        args (fn [& fields] fields)
        inputs [[:avatar :slot/name p]
                [:sync '空間/欄位 p :from->canonical]
                (args [:compiler-2/application p p] [0 :definition-value [:arg 1]] :literal)
                [] [[:empty []] []]
                [(symbol "") :a (symbol "") :b]
                (args (symbol "") p [] [:slot])
                (vec (range 80))
                [:mixed [false true nil 2N "a\nb"] [p]]
                [:avatar (array-map :s/a 1 :s/b 2) p]
                [:avatar (array-map :s/b 2 :s/a 1) p]
                [:canonical (with-meta 'x {:origin 'y})]
                [:canonical (with-meta p {:source 1})]
                [:avatar :a (assoc p :other 1)]]
        check #(doseq [x inputs] (is (= (expected-id x) (ids/derived-id x))))]
    (check)
    (binding [*print-readably* false] (check))
    (binding [*print-namespace-maps* false] (check))
    (binding [*print-meta* true] (check))
    (binding [*print-level* 1] (check))
    (binding [*print-length* 1] (check))))
