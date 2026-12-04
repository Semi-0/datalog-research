(ns graph.json-escape-test
  (:require [clojure.test :refer [deftest is]]
            [graph.json :as json]))

(deftest escaped-unicode-in-model-responses
  (is (= {:text "“run”—😀"} (json/read-json "{\"text\":\"\\u201crun\\u201d\\u2014\\ud83d\\ude00\"}")))
  (doseq [input ["\"\\uxxxx\"" "\"\\u12\""]]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"invalid Unicode escape" (json/read-json input)))))
