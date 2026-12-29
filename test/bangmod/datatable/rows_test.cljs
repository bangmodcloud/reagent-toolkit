(ns bangmod.datatable.rows-test
  (:require [bangmod.datatable.rows :as rows]
            [cljs.test :refer [deftest is testing]]))

(def ^:private users [{:id 1} {:id 2}])

(deftest a-fetcher-returns-the-rows
  (is (= users (rows/fetch users identity)))
  (is (= users (rows/fetch {:rows users} :rows)) "a keyword")
  (testing "in any collection, and always as a vector"
    (is (= users (rows/fetch (map identity users) identity)))
    (is (vector? (rows/fetch (map identity users) identity)))
    (is (vector? (rows/fetch users seq)))
    (is (= #{1 2} (set (rows/fetch #{1 2} identity)))))
  (testing "from a response, the way the docs do it"
    (is (= users (rows/fetch {:success? true :data users} #(:data %))))
    (is (= users (rows/fetch {:success? false :error {:status 500} :data users} #(:data %))))
    (is (= users (rows/fetch {:sse? true :connected? true :data users :error nil} #(:data %))))
    (is (= users (rows/fetch {:success? true :data {:orders users}} #(:orders (:data %)))))))

(deftest nothing-yet-is-no-rows
  (is (= [] (rows/fetch nil identity)))
  (is (= [] (rows/fetch [] identity)))
  (is (= [] (rows/fetch [] seq)) "a fetcher that returns nil")
  (testing "a fetcher is not called with nil"
    (is (= [] (rows/fetch nil #(throw (ex-info "called" {:with %}))))))
  (testing "a response without rows"
    (is (= [] (rows/fetch {:success? true :data []} #(:data %))))
    (is (= [] (rows/fetch {:success? true :data nil} #(:data %))) "a 204")
    (is (= [] (rows/fetch {:sse? true :connected? false :data nil} #(:data %))))
    (is (= [] (rows/fetch {:success? false :error {:status 500}} #(:data %))) "a failed request")
    (is (= [] (rows/fetch {:success? false :error {:status 500}} #(:orders (:data %)))))))

(defn- error-of [value fetcher]
  (try (rows/fetch value fetcher) nil
       (catch :default e e)))

(defn- example-for [value fetcher]
  (second (re-find #"\{:row-fetcher (.*)\}$" (ex-message (error-of value fetcher)))))

(deftest a-response-is-not-rows
  (testing "whatever came back, so that a forgotten fetcher never looks like an empty list"
    (doseq [response [{:success? true :data users}
                      {:success? true :data []}
                      {:success? true :data nil}
                      {:success? false :error {:status 500}}
                      {:success? false :error {:status 500} :data users}
                      {:sse? true :connected? false :data nil :error nil}
                      {:data users}
                      {:success? true :data {:total 0}}]]
      (is (= "#(:data %)" (example-for response identity)) (pr-str response))))
  (testing "a body that holds the rows deeper"
    (let [response {:success? true :data {:total 2 :orders users}}]
      (is (= "#(:orders (:data %))" (example-for response identity)))
      (is (= "#(:orders (:data %))" (example-for response #(:data %))))
      (is (= {:received {:total 2 :orders users}} (ex-data (error-of response #(:data %)))))
      (is (re-find #"got a map with the keys \[:total :orders\]"
                   (ex-message (error-of response #(:data %))))))))

(deftest what-is-not-rows-is-refused
  (testing "another map"
    (is (= "#(:orders %)" (example-for {:total 2 :orders users} identity)))
    (is (= "#(:items %)" (example-for {} identity)) "nothing that looks like rows"))
  (testing "values that are not collections"
    (is (re-find #"got \"<html>\"" (ex-message (error-of {:success? true :data "<html>"} :data))))
    (is (= "#(:items (:data %))" (example-for {:success? true :data "<html>"} :data)))
    (is (some? (error-of {:success? true :data false} :data)))
    (is (some? (error-of 42 identity)))
    (is (some? (error-of "text" identity))))
  (testing "a fetcher that misses the rows"
    (is (= "identity" (example-for users count)))
    (is (= "#(:data %)" (example-for {:success? true :data users} :success?))))
  (testing "a long value is cut short"
    (is (> 300 (count (ex-message (error-of (apply str (repeat 5000 "x")) identity)))))))

(deftest a-total-is-fetched
  (is (= 2 (rows/fetch-total users count false)))
  (is (= 2 (rows/fetch-total {:success? true :data users} #(count (:data %)) false)))
  (is (= 45 (rows/fetch-total {:success? true
                               :data     {:content users
                                          :page    {:size 2 :number 0 :totalElements 45 :totalPages 23}}}
                              #(get-in % [:data :page :totalElements]) true)))
  (is (= 0 (rows/fetch-total [] count false)))
  (testing "nil is not known"
    (is (nil? (rows/fetch-total nil #(throw (ex-info "called" {:with %})) false)) "not called")
    (is (nil? (rows/fetch-total {:success? false :error {:status 500}}
                                #(get-in % [:data :page :totalElements]) true)))))

(defn- total-error [value fetcher one-page?]
  (try (rows/fetch-total value fetcher one-page?) nil
       (catch :default e (ex-message e))))

(deftest what-is-not-a-total-is-refused
  (doseq [[x shown] [[-1 "-1"] [2.5 "2.5"] ["45" "\"45\""] [true "true"]
                     [{:size 2 :totalElements 45} "a map with the keys [:size :totalElements]"]]
          one-page? [true false]]
    (is (= (str "datatable: the total must be an integer from 0, or nil when it is not known, but"
                " got " shown)
           (total-error users (constantly x) one-page?))))
  (is (some? (total-error users (constantly ##NaN) false)))
  (testing "the rows themselves: count them"
    (doseq [[value fetcher example]
            [[users identity "count"]
             [{:success? true :data users} :data "#(count (:data %))"]
             [{:success? true :data {:orders users}} #(:orders (:data %)) "#(count (:orders (:data %)))"]
             [{:rows users} :rows "#(count (:rows %))"]]]
      (is (re-find #"got \[\{:id 1\} \{:id 2\}\]\. Count the rows, e\.g\. "
                   (total-error value fetcher false)))
      (is (= (str "{:total-fetcher " example "}")
             (re-find #"\{:total-fetcher .*$" (total-error value fetcher false))))))
  (testing "but not those of one page"
    (is (re-find #"rows of one page\. Take the number that the server sent"
                 (total-error {:success? true :data {:content users}} #(:content (:data %)) true)))))

(defn- key-of [element]
  (:key (meta element)))

(deftest a-row-gets-its-key
  (is (= 7 (key-of (rows/with-key [:tr] 7 0))))
  (is (= [:tr [:td 1]] (rows/with-key [:tr [:td 1]] 7 0)) "the element itself is unchanged")
  (is (= {:key 7 :other 1} (meta (rows/with-key ^{:other 1} [:tr] 7 0))) "other metadata stays")
  (testing "from its index when it has none, which cannot equal another row's id"
    (is (some? (key-of (rows/with-key [:tr] nil 0))))
    (is (not= (key-of (rows/with-key [:tr] nil 1)) (key-of (rows/with-key [:tr] nil 2))))
    (is (not= (str (key-of (rows/with-key [:tr] nil 1))) (str (key-of (rows/with-key [:tr] 1 0))))))
  (testing "false is a key like any other"
    (is (false? (key-of (rows/with-key [:tr] false 0))))))

(deftest a-key-the-body-set-wins
  (is (= "own" (key-of (rows/with-key ^{:key "own"} [:tr] 7 0))))
  (testing "in props: no metadata is added, as Reagent would prefer that to the props"
    (doseq [element [[:tr {:key "own"}]
                     [:<> {:key "own"} [:tr]]
                     [(fn [_]) {:key "own"}]
                     [:> "tr" {:key "own"}]
                     [:f> (fn [_]) {:key "own"}]
                     [:r> "tr" #js {:key "own"}]]]
      (is (nil? (key-of (rows/with-key element 7 0))) (pr-str element))))
  (testing "props without a key"
    (doseq [element [[:tr {:class "a"}] [:tr nil] [:> "tr" {}] [:r> "tr" #js {}] [:r> "tr" nil]]]
      (is (= 7 (key-of (rows/with-key element 7 0))) (pr-str element)))))

(deftest what-cannot-take-a-key-is-left-alone
  (is (nil? (rows/with-key nil 7 0)))
  (is (= "text" (rows/with-key "text" 7 0)))
  (is (= '([:tr]) (rows/with-key (list [:tr]) 7 0))))
