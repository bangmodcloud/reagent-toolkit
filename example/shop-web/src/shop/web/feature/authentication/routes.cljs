(ns shop.web.feature.authentication.routes
  (:require [shop.web.feature.authentication.view-login :as login]))

(def routes
  ["" {"/login" [:login login/page]}])
