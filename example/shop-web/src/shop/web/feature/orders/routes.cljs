(ns shop.web.feature.orders.routes
  (:require [shop.web.feature.orders.view-detail :as detail]
            [shop.web.feature.orders.view-list :as orders]))

(def routes
  ["" {"/orders" [:orders orders/page]
       ["/orders/" :id] [:order-detail detail/page]}])
