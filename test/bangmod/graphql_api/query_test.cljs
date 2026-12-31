(ns bangmod.graphql-api.query-test
  (:require [bangmod.graphql-api.query :as query]
            [cljs.test :refer [deftest is testing]]
            [clojure.string :as str]))

(defn- lines [& xs]
  (str (str/join "\n" xs) "\n"))

(deftest arguments-are-variables-of-the-operation
  (is (= (lines "query user($id: ID!, $active: Boolean) {"
                "  user(id: $id, active: $active){"
                "    id"
                "    name"
                "  }"
                "}")
         (query/query-string :query [:user {:fn-args [:id :ID! :active :Boolean]}
                                     [:_props :id :name]])))
  (testing "a type that is no plain keyword, such as a list, is written as it is"
    (is (str/starts-with?
          (query/query-string :query [:users {:fn-args [:ids "[ID!]!"]} [:_props :id]])
          "query users($ids: [ID!]!) {\n  users(ids: $ids){")))
  (testing "without fields"
    (is (= (lines "mutation logOut($everywhere: Boolean) {"
                  "  logOut(everywhere: $everywhere)"
                  "}")
           (query/query-string :mutation [:logOut {:fn-args [:everywhere :Boolean]}])))))

(deftest a-query-without-arguments-asks-for-its-field
  (let [with-fields (lines "query users {"
                           "  users {"
                           "    id"
                           "  }"
                           "}")]
    (is (= with-fields (query/query-string :query [:users [:_props :id]])))
    (is (= with-fields (query/query-string :query [:users {} [:_props :id]])))
    (is (= with-fields (query/query-string :query [:users {:fn-args []} [:_props :id]]))))
  (testing "without fields"
    (is (= (lines "query version {"
                  "  version"
                  "}")
           (query/query-string :query [:version])))
    (is (= (lines "subscription tick {"
                  "  tick"
                  "}")
           (query/query-string :subscription [:tick {}])))))

(deftest nested-fields
  (is (= (lines "subscription post($id: ID!) {"
                "  post(id: $id){"
                "    id"
                "    title"
                "    author {"
                "      name"
                "      address {"
                "        city"
                "      }"
                "    }"
                "    note"
                "  }"
                "}")
         (query/query-string :subscription
                             [:post {:fn-args [:id :ID!]}
                              [:_props :id :title]
                              [:author
                               [:_props :name]
                               [:address [:_props :city]]]
                              [:note]])))
  (testing "the same below a query without arguments"
    (is (= (lines "query me {"
                  "  me {"
                  "    address {"
                  "      city"
                  "    }"
                  "  }"
                  "}")
           (query/query-string :query [:me [:address [:_props :city]]])))))

(deftest inline-fragments
  (is (= (lines "query search($text: String!) {"
                "  search(text: $text){"
                "    ... on Person {"
                "      email"
                "      address {"
                "        city"
                "      }"
                "    }"
                "    ... on Company {"
                "      taxId"
                "    }"
                "  }"
                "}")
         (query/query-string :query
                             [:search {:fn-args [:text :String!]}
                              [:_on :Person [:_props :email] [:address [:_props :city]]]
                              [:_on :Company [:_props :taxId]]]))))

(deftest alias-of-asks-for-a-field-under-another-name
  (is (= (lines "subscription colleague($id: ID!) {"
                "  colleague: user(id: $id){"
                "    name"
                "  }"
                "}")
         (query/query-string :subscription
                             [:colleague {:fn-args [:id :ID!] :alias-of :user} [:_props :name]])))
  (testing "without arguments"
    (is (= (lines "query everyone {"
                  "  everyone: users {"
                  "    id"
                  "  }"
                  "}")
           (query/query-string :query [:everyone {:alias-of :users} [:_props :id]])))
    (is (= (lines "query build {"
                  "  build: version"
                  "}")
           (query/query-string :query [:build {:alias-of :version}])))))

(deftest arguments-below-the-top-throw
  (doseq [[label spec]
          {"a field"        [:user [:friends {:fn-args [:first :Int]} [:_props :id]]]
           "deeper"         [:user [:team [:friends {:fn-args [:first :Int]}]]]
           "in a fragment"  [:user [:_on :Person [:friends {:fn-args [:first :Int]}]]]
           "beside its own" [:user {:fn-args [:id :ID!]}
                             [:friends {:fn-args [:first :Int]} [:_props :id]]]}]
    (testing label
      (is (thrown-with-msg? js/Error #"the field :friends of the query :user has :fn-args"
                            (query/query-string :query spec)))
      (is (= {:query :user :field :friends}
             (try (query/query-string :query spec) (catch :default e (ex-data e)))))))
  (testing "an empty list of arguments is none"
    (is (= (query/query-string :query [:user [:friends [:_props :id]]])
           (query/query-string :query [:user [:friends {:fn-args []} [:_props :id]]])))))

(deftest an-alias-below-the-top-throws
  (doseq [[label spec] {"a field"        [:user [:mates {:alias-of :friends} [:_props :id]]]
                        "without fields" [:user [:mates {:alias-of :friends}]]
                        "in a fragment"  [:user [:_on :Person [:mates {:alias-of :friends}]]]
                        "beside its own" [:user {:alias-of :person}
                                          [:mates {:alias-of :friends} [:_props :id]]]}]
    (testing label
      (is (thrown-with-msg? js/Error #"the field :mates of the query :user has :alias-of"
                            (query/query-string :query spec)))
      (is (= {:query :user :field :mates}
             (try (query/query-string :query spec) (catch :default e (ex-data e))))))))

(deftest an-argument-without-a-type-throws
  (doseq [spec [[:user {:fn-args [:id]} [:_props :id]]
                [:user {:fn-args [:id :ID! :name]} [:_props :id]]
                [:user {:fn-args [:id :ID! :name]}]]]
    (is (thrown-with-msg? js/Error #"the query :user has an odd number of items in :fn-args, \[:id"
                          (query/query-string :mutation spec)))
    (is (= {:query :user :field :user}
           (try (query/query-string :mutation spec) (catch :default e (ex-data e)))))))

(deftest a-name-that-is-not-declared-throws
  (let [queries {:shop {:query        {:user "query user …"}
                        :subscription {:user "subscription user …"}}}]
    (is (nil? (query/ensure-declared queries :shop :query :user)))
    (doseq [[message api-name query-type query-name]
            [["Query not found: usr in API: shop" :shop :query :usr]
             ["Mutation not found: user in API: shop" :shop :mutation :user]
             ["Subscription not found: usr in API: shop" :shop :subscription :usr]
             ["Query not found: user in API: shp" :shp :query :user]
             ["Query not found: nil in API: shop" :shop :query nil]]]
      (testing message
        (let [e (try (query/ensure-declared queries api-name query-type query-name)
                     (catch :default e e))]
          (is (= message (ex-message e)))
          (is (= {:api-name api-name :query-type query-type :query-name query-name}
                 (ex-data e))))))))

(deftest a-spec-that-is-no-collection-throws
  (is (thrown-with-msg? js/Error #"must be a collection" (query/query-string :query :users)))
  (is (thrown-with-msg? js/Error #"must be a collection" (query/query-string :query [:users :id]))))

(deftest query-strings-are-kept-by-name
  (is (= {:version "query version {\n  version\n}\n"
          :users   "query users {\n  users {\n    id\n  }\n}\n"}
         (query/query-strings :query [[:version] [:users [:_props :id]]])))
  (testing "a spec without queries of one type"
    (is (= {} (query/query-strings :mutation nil)))
    (is (= {} (query/query-strings :mutation [])))))
