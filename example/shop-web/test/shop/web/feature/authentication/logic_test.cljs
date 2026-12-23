(ns shop.web.feature.authentication.logic-test
  (:require [bangmod.router.core :as router]
            [cljs.test :refer-macros [deftest is]]
            [shop.web.feature.authentication.logic :as logic]))

(deftest the-token-s-roles-say-who-is-an-admin
  (is (logic/admin? {:sub "u-1" :roles ["ADMIN"]}))
  (is (not (logic/admin? {:sub "u-1" :roles ["CUSTOMER"]})))
  (is (not (logic/admin? nil))))

(deftest a-remembered-route-leads-back-to-where-it-was
  (router/register-routes ["" {"/auth-test/list" [:auth-test/list (fn [] [:p])]
                               ["/auth-test/" :id] [:auth-test/one (fn [] [:p])]}])
  (doseq [path ["/auth-test/list" "/auth-test/o-1" "/auth-test/o-1?from=list"]]
    (is (= path (apply router/url-for (logic/url-args (router/match-path path)))))))
