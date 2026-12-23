(ns shop.web.api.response-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [shop.web.api.response :as response]))

(def ^:private accepted
  {:success? true :data {:status "success" :data {:order-id "o-1"}}})

(def ^:private refused
  {:success? false
   :data {:status 422 :status-text "Unprocessable Entity" :failure :error
          :response {:status "error" :error "the order is already paid" :reason "order-already-paid"}}})

(def ^:private unanswered
  {:success? false :data {:status 0 :status-text "Request failed." :failure :failed}})

(deftest a-success-has-a-payload-and-nothing-else
  (is (= {:order-id "o-1"} (response/payload accepted)))
  (is (nil? (response/error-message accepted)))
  (is (nil? (response/reason accepted))))

(deftest a-refusal-has-a-sentence-and-the-rule-s-word
  (is (= "the order is already paid" (response/error-message refused)))
  (is (= "order-already-paid" (response/reason refused)))
  (is (nil? (response/payload refused))))

(defn- refused-401 [body]
  {:success? false :data {:status 401 :failure :error :response (assoc body :status "error")}})

(deftest only-a-401-says-there-is-no-session
  (is (response/unauthorized? (refused-401 {:error "No active session"})))
  (doseq [res [accepted refused unanswered {:success? false :data {:status 503}}]]
    (is (not (response/unauthorized? res)))))

(deftest a-token-that-could-not-be-reloaded-is-not-explained-in-the-server-s-words
  (is (nil? (response/error-message (refused-401 {:error "Token expired" :reason "token-stale"}))))
  (is (= "Invalid token" (response/error-message (refused-401 {:error "Invalid token"})))))

(deftest a-failure-without-a-body-reads-as-nothing
  (doseq [read-it [response/payload response/error-message response/reason]]
    (is (nil? (read-it unanswered)))))

(deftest a-failure-no-rule-was-involved-in-has-no-reason
  (testing "an absent order, a taken email"
    (doseq [[status message] [[404 "Order not found"] [409 "email already registered"]]]
      (let [res {:success? false
                 :data {:status status :response {:status "error" :error message}}}]
        (is (= message (response/error-message res)))
        (is (nil? (response/reason res)))))))
