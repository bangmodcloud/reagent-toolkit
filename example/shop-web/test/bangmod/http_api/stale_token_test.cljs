(ns bangmod.http-api.stale-token-test
  "Which of shop-api's refusals the toolkit answers with a token reload, and which with a sign-in."
  (:require [bangmod.http-api.retry :as retry]
            [cljs.test :refer-macros [deftest is testing]]))

(defn- failure [status body]
  {:success? false :data {:status status :failure :error :response body}})

(def ^:private stale (failure 401 {:status "error" :error "Token expired" :reason "token-stale"}))
(def ^:private invalid (failure 401 {:status "error" :error "Invalid token"}))
(def ^:private forbidden (failure 403 {:status "error" :error "Admin privilege required"}))

(deftest a-stale-token-is-reloaded
  (is (= [true false false] (map (comp boolean retry/token-stale-401?) [stale invalid forbidden])))
  (is (not (retry/token-stale-401? {:success? true :data {:status "success"}}))))

(deftest any-other-401-is-the-end-of-the-session
  (is (= [false true false] (map (comp boolean retry/session-over-401?) [stale invalid forbidden]))))

(deftest only-a-stale-token-is-reloaded-before-a-stream-opens-again
  (testing "the three reasons shop-api closes a stream for"
    (is (= [true false false]
           (map (comp boolean retry/reload-before-reopen?)
                ["token-stale" "token-expired" "subscriber-dropped"])))))
