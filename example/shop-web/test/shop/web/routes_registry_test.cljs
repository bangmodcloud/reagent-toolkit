(ns shop.web.routes-registry-test
  "Which address opens which screen, through the router's public API. The views cannot load without
   a browser, so the app's tables are registered with their components still symbols, and under
   keywords of this test's own: the registry is global and cannot be emptied."
  (:require [bangmod.router.core :as router]
            [cljs.test :refer-macros [deftest is use-fixtures]]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [shop.web.source :as source]))

(defn- app-route-tables []
  (keep (fn [[file forms]]
          (when (str/ends-with? file "/routes.cljs") (source/route-table forms)))
        (source/tree)))

(defn- under-test-keywords [table]
  (let [leaf? (set (source/route-leaves table))]
    (walk/prewalk #(if (leaf? %) [(keyword "routes-test" (name (first %))) (second %)] %) table)))

(defonce ^:private registered
  (delay (doseq [table (app-route-tables)]
           (router/register-routes (under-test-keywords table)))))

(use-fixtures :once {:before #(force registered)})

(deftest every-address-opens-its-screen
  (doseq [[path handler route-params] [["/" :catalog {}]
                                       ["/login" :login {}]
                                       ["/orders" :orders {}]
                                       ["/orders/o-1" :order-detail {:id "o-1"}]
                                       ["/admin/orders" :admin-orders {}]]]
    (is (= {:handler (keyword "routes-test" (name handler)) :route-params route-params :query-params {}}
           (router/match-path path))
        path))
  (is (nil? (router/match-path "/nowhere"))))

(deftest there-are-five-screens-and-no-two-share-a-keyword
  (let [routes (map first (mapcat source/route-leaves (app-route-tables)))
        ours? #(= "routes-test" (namespace %))
        {:keys [routed duplicates orphan-routes orphan-registrations]} (router/registration-report)]
    (is (= #{:login :catalog :orders :order-detail :admin-orders} (set routes)))
    (is (= 5 (count routes) (count (filter ours? routed))))
    (is (= [] (filter ours? (concat duplicates orphan-routes orphan-registrations))))))

(deftest a-repeated-keyword-is-refused
  (router/register-routes ["" {"/registry-test/once" [:registry-test/repeated (fn [] [:p])]}])
  (is (thrown? js/Error
               (router/register-routes
                ["" {"/registry-test/again" [:registry-test/repeated (fn [] [:p])]}]))))
