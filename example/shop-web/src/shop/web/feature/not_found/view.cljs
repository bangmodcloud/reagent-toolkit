(ns shop.web.feature.not-found.view
  (:require [bangmod.router.core :as router]))

(defn not-found-panel []
  [:main.shop-door
   [:h1 "Page not found"]
   [:p "There is nothing at this address."]
   [:a.btn.btn-primary {:href (router/url-for :catalog)} "Go to the catalog"]])
