(ns shop.web.common.stream-test
  (:require [cljs.test :refer-macros [deftest is]]
            [shop.web.common.stream :as stream]))

(deftest not-found-is-the-answer-to-this-stream
  (let [handle (atom {:error nil})]
    (is (not (stream/not-found? handle)))
    (swap! handle assoc :error "connection lost")
    (is (not (stream/not-found? handle)))
    (swap! handle assoc :error "HTTP 404")
    (is (stream/not-found? handle))))
