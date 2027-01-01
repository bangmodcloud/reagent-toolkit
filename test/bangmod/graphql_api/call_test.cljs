(ns bangmod.graphql-api.call-test
  (:require [bangmod.graphql-api.call :as call]
            [clojure.core.async :as a]
            [cljs.test :refer [async deftest is testing]]))

;; ===== answers =====

(deftest an-answer-in-the-shape-of-http-api
  (testing "the value of the query, without the map that names it"
    (is (= {:success? true :data {:id "1"}} (call/result :product {:data {:product {:id "1"}}})))
    (is (= {:success? true :data []} (call/result :products {:data {:products []}})))
    (is (= {:success? true :data "7"} (call/result :version {:data {:version "7"}})))
    (is (= {:success? true :data false} (call/result :open {:data {:open false}}))))
  (testing "no such record is a success without data"
    (is (= {:success? true :data nil} (call/result :product {:data {:product nil}}))))
  (testing "an empty list of errors is no error"
    (is (= {:success? true :data 1} (call/result :n {:data {:n 1} :errors []})))
    (is (= {:success? true :data 1} (call/result :n {:data {:n 1} :errors nil})))))

(deftest a-failed-answer
  (let [errors [{:message "No such shop."} {:message "second"}]]
    (is (= {:success? false :error {:message "No such shop." :errors errors}}
           (call/result :product {:data {:product nil} :errors errors})))
    (testing "the part that worked comes along"
      (is (= {:success? false :data {:id "1"} :error {:message "No such shop." :errors errors}}
             (call/result :product {:data {:product {:id "1"}} :errors errors})))))
  (testing "the status of a request that failed"
    (let [errors [{:message "The HTTP call failed." :extensions {:status 401}}]]
      (is (= {:message "The HTTP call failed." :errors errors :status 401}
             (:error (call/result :product {:errors errors}))))
      (is (= 0 (get-in (call/result :x {:errors [{:message "m" :extensions {:status 0}}]})
                       [:error :status])))))
  (testing "one map instead of a list, as a websocket delivers it"
    (is (= {:message "Syntax error" :errors [{:message "Syntax error"}]}
           (:error (call/result :product {:errors {:message "Syntax error"}})))))
  (testing "there is always a text, for a form that takes nil as a success"
    (doseq [errors [[{}] [{:message nil}] [{:message " "}] [{:message {:text "x"}}] {:code 7}]]
      (is (= "The server answered with an error."
             (get-in (call/result :product {:errors errors}) [:error :message]))
          (pr-str errors)))
    (is (= "second" (get-in (call/result :x {:errors [{} {:message "second"}]}) [:error :message])))
    (is (= "refused" (get-in (call/result :x {:errors "refused"}) [:error :message])))))

(deftest what-is-not-a-graphql-answer-is-a-failure
  (doseq [response [nil "" "<html>" {} {:message "hello"} {:errors nil} {:errors {}}]]
    (let [{:keys [success? error]} (call/result :product response)]
      (is (false? success?) (pr-str response))
      (is (= {:message "The server did not send a GraphQL answer." :errors [] :response response}
             error)))))

;; ===== one request =====

(defn- asked
  "Asks through a transport that answers only when the test calls `:answer!`."
  [timeout-ms]
  (let [callback (atom nil)
        gave-up  (atom 0)]
    {:channel (call/ask! {:query-name :product
                          :timeout-ms timeout-ms
                          :fire!      #(reset! callback %)
                          :give-up!   #(swap! gave-up inc)})
     :answer! (fn [response] (@callback response))
     :gave-up gave-up}))

(deftest a-request-delivers-its-result
  (async done
    (a/go
      (let [{:keys [channel answer! gave-up]} (asked 200)]
        (answer! {:data {:product {:id "1"}}})
        (answer! {:data {:product {:id "again"}}})
        (is (= {:success? true :data {:id "1"}} (a/<! channel)))
        (a/<! (a/timeout 250))
        (is (zero? @gave-up) "the timeout after an answer does nothing"))
      (testing "an empty body, which a channel could not deliver as it is"
        (let [{:keys [channel answer!]} (asked 200)]
          (answer! nil)
          (is (false? (:success? (a/<! channel))))))
      (done))))

(deftest a-request-without-an-answer-fails-after-the-timeout
  (async done
    (a/go
      (let [{:keys [channel answer! gave-up]} (asked 40)]
        (is (= {:success? false
                :error    {:message "The server did not answer in time." :errors [] :status -1}}
               (a/<! channel)))
        (is (= 1 @gave-up))
        (answer! {:data {:product {:id "late"}}})
        (is (nil? (a/<! channel)) "a late answer is ignored"))
      (done))))

;; ===== what a query shows =====

(defn- a-call
  "The atoms of a call, and `:cleared!` for what `clear-cache!` does to it."
  []
  (let [a-cleared (atom 0)]
    {:a-stored (atom nil) :a-latest (atom 0) :a-cleared a-cleared}))

(defn- shows [{:keys [a-stored a-cleared]}]
  (call/visible @a-stored @a-cleared))

(defn- request!
  "Sends one request for `owner`, and returns the channel on which the test delivers its result."
  [the-call owner]
  (let [c (a/chan 1)]
    (call/request! the-call owner c)
    c))

(defn- deliver!
  "Delivers, and waits until the call had the chance to take it."
  [c result]
  (a/go (a/>! c result)
        (a/<! (a/timeout 5))))

(defn- ok [data] {:success? true :data data})
(defn- failed [message] {:success? false :error {:message message :errors []}})

(deftest the-latest-request-wins
  (async done
    (a/go
      (testing "the later one answers first"
        (let [x (a-call)
              a (request! x 1)
              b (request! x 2)]
          (is (nil? (shows x)))
          (a/<! (deliver! b (ok "B")))
          (is (= (ok "B") (shows x)))
          (a/<! (deliver! a (ok "A")))
          (is (= (ok "B") (shows x)))))
      (testing "the earlier one answers first"
        (let [x (a-call)
              a (request! x 1)
              b (request! x 2)]
          (a/<! (deliver! a (ok "A")))
          (is (nil? (shows x)) "it was asked for something else since")
          (a/<! (deliver! b (ok "B")))
          (is (= (ok "B") (shows x)))))
      (testing "the answer before stays until the new one is there"
        (let [x (a-call)]
          (a/<! (deliver! (request! x 1) (ok "A")))
          (let [b (request! x 2)]
            (is (= (ok "A") (shows x)))
            (a/<! (deliver! b (ok "B")))
            (is (= (ok "B") (shows x))))))
      (done))))

(deftest two-calls-do-not-see-each-other
  (async done
    (a/go
      (let [x (a-call)
            y (a-call)
            a (request! x 1)
            b (request! y 2)]
        (a/<! (deliver! a (ok "A")))
        (is (nil? (shows y)))
        (a/<! (deliver! b (ok "B")))
        (is (= [(ok "A") (ok "B")] [(shows x) (shows y)])))
      (done))))

(deftest a-failed-refresh-keeps-the-data
  (testing "of the same record"
    (let [shown (call/after-request nil 1 (ok "A"))]
      (is (= (assoc (failed "x") :data "A") (call/after-request shown 1 (failed "x"))))
      (testing "after a second failure too, until a success"
        (let [again (-> shown (call/after-request 1 (failed "x")) (call/after-request 1 (failed "y")))]
          (is (= (assoc (failed "y") :data "A") again))
          (is (= (ok "B") (call/after-request again 1 (ok "B"))))))))
  (testing "not of another one, which would be read as the answer"
    (let [shown (-> nil (call/after-request 1 (ok "A")) (call/after-request 2 (failed "x")))]
      (is (= (failed "x") shown))
      (is (= (failed "y") (call/after-request shown 1 (failed "y"))) "and it does not come back")))
  (testing "a failure that brought data of its own shows that"
    (is (= (assoc (failed "x") :data "part")
           (-> nil (call/after-request 1 (ok "A"))
               (call/after-request 1 (assoc (failed "x") :data "part"))))))
  (testing "nothing was there"
    (is (= (failed "x") (call/after-request nil 1 (failed "x"))))))

(deftest clear-cache-empties-a-call
  (async done
    (a/go
      (let [x (a-call)]
        (a/<! (deliver! (request! x 1) (ok "A")))
        (let [late (request! x 1)]
          (swap! (:a-cleared x) inc)
          (is (nil? (shows x)))
          (a/<! (deliver! late (ok "late")))
          (is (nil? (shows x)) "an answer on its way may be for a user who has signed out"))
        (testing "and the data before it does not come back beside an error"
          (a/<! (deliver! (request! x 1) (failed "x")))
          (is (= (failed "x") (shows x)))))
      (done))))

;; ===== what a subscription shows =====

(deftest pushes
  (let [one (call/after-push nil (ok {:id 1}))]
    (is (= {:data {:id 1} :message-count 1 :error nil} one))
    (testing "an equal one counts"
      (is (= {:data {:id 1} :message-count 2 :error nil} (call/after-push one (ok {:id 1})))))
    (testing "nil and false are data"
      (is (= {:data nil :message-count 1 :error nil} (call/after-push nil (ok nil))))
      (is (= {:data false :message-count 2 :error nil} (call/after-push one (ok false)))))
    (testing "an error stands beside the last data, until the next push"
      (let [shown (call/after-push one (failed "x"))]
        (is (= {:data {:id 1} :message-count 1 :error {:message "x" :errors []}} shown))
        (is (= {:data {:id 2} :message-count 2 :error nil} (call/after-push shown (ok {:id 2}))))))
    (testing "an error that brought data"
      (is (= {:data "part" :message-count 2 :error {:message "x" :errors []}}
             (call/after-push one (assoc (failed "x") :data "part")))))
    (testing "the first push is an error"
      (is (= {:data nil :message-count 0 :error {:message "x" :errors []}}
             (call/after-push nil (failed "x")))))))
