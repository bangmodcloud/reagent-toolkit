(ns bangmod.http-api.sse-test
  "What shop-api's stream answers make the toolkit do: the half of it that needs no browser."
  (:require [bangmod.http-api.sse :as sse]
            [cljs.test :refer-macros [deftest is testing]]))

(deftest a-stream-opens-at-the-read-s-own-address
  (is (= "http://localhost:3014/api/orders" (sse/stream-url "http://localhost:3014" "/api/orders" nil nil)))
  (is (= "http://localhost:3014/api/orders/o-1"
         (sse/stream-url "http://localhost:3014" "/api/orders/:id" {:id "o-1"} nil)))
  (testing "an id cannot change the path"
    (is (= "/api/orders/..%2Fadmin%2Forders" (sse/stream-url nil "/api/orders/:id" {:id "../admin/orders"} nil)))))

(deftest each-answer-of-the-server-has-its-own-recovery
  (testing "a stream it opened"
    (is (= :open (sse/response-action 200 "text/event-stream; charset=utf-8" nil))))
  (testing "a token older than its user's last change"
    (is (= :reload-token (sse/response-action 401 "application/json" "token-stale"))))
  (testing "no session at all"
    (is (= :session-over (sse/response-action 401 "application/json" nil))))
  (testing "no such order, too many streams, no answer: tried again later"
    (is (= [:backoff :backoff :backoff]
           (map #(sse/response-action % "application/json" nil) [404 503 nil])))))
