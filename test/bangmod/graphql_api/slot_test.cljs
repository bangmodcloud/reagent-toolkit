(ns bangmod.graphql-api.slot-test
  (:require [bangmod.graphql-api.slot :as slot]
            [cljs.test :refer [deftest is testing]]))

(def ^:private response {:data {:thing {:id 1}}})

(defn- keep?
  "Whether `response` stays when a slot subscribed as [auth variables] is subscribed anew."
  ([before after] (keep? before after response))
  ([[auth variables] [new-auth new-variables] response]
   (slot/keep-response? (slot/owner auth variables) (slot/owner new-auth new-variables) response)))

(deftest a-new-token-of-the-same-user-keeps-the-response
  (is (keep? [{:token "t1" :user-id "u1"} {:id 1 :accessToken "t1"}]
             [{:token "t2" :user-id "u1"} {:id 1 :accessToken "t2"}])))

(deftest another-record-or-user-does-not
  (testing "other variables"
    (is (not (keep? [{:user-id "u1"} {:id 1 :accessToken "t1"}]
                    [{:user-id "u1"} {:id 2 :accessToken "t1"}]))))
  (testing "another user"
    (is (not (keep? [{:user-id "u1"} {:id 1}] [{:user-id "u2"} {:id 1}]))))
  (testing "a user the provider does not know, although nothing seems to have changed"
    (is (not (keep? [{:token "t1"} {:id 1}] [{:token "t1"} {:id 1}])))
    (is (not (keep? [{} {:id 1}] [{} {:id 1}]))))
  (testing "a slot that nobody owns"
    (is (not (slot/keep-response? nil (slot/owner {:user-id "u1"} {:id 1}) response)))
    (is (not (slot/keep-response? nil (slot/owner nil {:id 1}) response)))))

(deftest an-error-or-an-empty-response-is-not-kept
  (doseq [response [nil
                    {:errors [{:message "x"}]}
                    {:data {:thing {:id 1}} :errors [{:message "x"}]}
                    {:data nil}]]
    (is (not (keep? [{:user-id "u1"} {:id 1}] [{:user-id "u1"} {:id 1}] response))
        (pr-str response))))

(deftest without-a-provider
  (testing "the same variables, as after a reconnect"
    (is (keep? [nil {:id 1 :accessToken "t1"}] [nil {:id 1 :accessToken "t1"}])))
  (testing "any other variable, the token included, as it may be another user's"
    (is (not (keep? [nil {:id 1 :accessToken "t1"}] [nil {:id 1 :accessToken "t2"}])))
    (is (not (keep? [nil {:id 1}] [nil {:id 2}]))))
  (testing "a provider registered in between"
    (is (not (keep? [nil {:id 1}] [{:user-id "u1"} {:id 1}])))
    (is (not (keep? [{:user-id "u1"} {:id 1}] [nil {:id 1}])))))

(deftest the-token-sent-after-a-reconnect
  (is (= {:id 1 :accessToken "t2"}
         (slot/with-current-token {:token "t2" :user-id "u1"} {:id 1 :accessToken "t1"})))
  (testing "only where the variables have one"
    (is (= {:id 1} (slot/with-current-token {:token "t2" :user-id "u1"} {:id 1}))))
  (testing "without a provider they stay as they are"
    (is (= {:id 1 :accessToken "t1"} (slot/with-current-token nil {:id 1 :accessToken "t1"}))))
  (testing "signed out"
    (is (= {:id 1 :accessToken nil} (slot/with-current-token {} {:id 1 :accessToken "t1"})))))

(deftest what-is-sent-again-after-a-reconnect
  (let [variables {:id 1 :accessToken "t1"}]
    (testing "without a provider everything"
      (is (true? (slot/send-again? nil nil variables)))
      (is (true? (slot/send-again? "u1" nil variables))))
    (testing "for the same user"
      (is (true? (slot/send-again? "u1" {:token "t2" :user-id "u1"} variables)))
      (is (true? (slot/send-again? "u1" {:token nil :user-id "u1"} variables))))
    (testing "not for another user, nor after a logout"
      (is (false? (slot/send-again? "u1" {:token "t2" :user-id "u2"} variables)))
      (is (false? (slot/send-again? "u1" {:token nil :user-id nil} variables)))
      (is (false? (slot/send-again? "u1" {} variables)))
      (is (false? (slot/send-again? "u1" {:token "t2" :user-id "u2"} {:id 1}))))
    (testing "a user the provider does not know, until the token is gone"
      (is (true? (slot/send-again? nil {:token "t2"} variables)))
      (is (true? (slot/send-again? nil {:token "t2" :user-id "u1"} variables)))
      (is (false? (slot/send-again? nil {} variables)))
      (is (true? (slot/send-again? nil {} {:id 1})))
      (is (true? (slot/send-again? nil {} {:id 1 :accessToken nil}))))))

(deftest the-slot-of-a-query
  (is (= [:shop :stock] (slot/slot-key :shop :stock nil)))
  (is (= [:shop :stock :left] (slot/slot-key :shop :stock :left)))
  (testing "an id is any value"
    (is (= [:shop :stock [:stock 7]] (slot/slot-key :shop :stock [:stock 7])))
    (is (= [:shop :stock 0] (slot/slot-key :shop :stock 0)))
    (is (= [:shop :stock false] (slot/slot-key :shop :stock false)))))

(deftest the-callers-of-a-slot-are-counted
  (let [left  [:shop :stock :left]
        right [:shop :stock :right]]
    (is (= {left 1} (slot/retain {} left)))
    (is (= {left 2 right 1} (-> {} (slot/retain left) (slot/retain right) (slot/retain left))))
    (testing "the entry goes with the last caller"
      (is (= {left 1} (slot/release {left 2} left)))
      (is (= {} (slot/release {left 1} left)))
      (is (= {right 3} (slot/release {left 1 right 3} left))))
    (testing "a slot that nobody holds stays as it is"
      (is (= {} (slot/release {} left)))
      (is (= {right 1} (slot/release {right 1} left))))))

(deftest a-slot-is-removed-with-the-maps-that-it-leaves-empty
  (let [path [:shop :subscription :stock :left]]
    (is (= {} (slot/dissoc-in {:shop {:subscription {:stock {:left 1}}}} path)))
    (is (= {:shop {:subscription {:stock {:right 2}}}}
           (slot/dissoc-in {:shop {:subscription {:stock {:left 1 :right 2}}}} path)))
    (is (= {:shop {:query {:products 1}}}
           (slot/dissoc-in {:shop {:query {:products 1} :subscription {:stock {:left 1}}}} path)))
    (testing "nothing is there"
      (is (= {} (slot/dissoc-in {} path)))
      (is (= {:shop {:query {:products 1}}}
             (slot/dissoc-in {:shop {:query {:products 1}}} path))))))
