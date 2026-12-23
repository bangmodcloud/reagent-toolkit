(ns shop.web.api.core
  (:require [shop.web.api.bff :as bff]
            [shop.web.api.catalog :as catalog]
            [shop.web.api.orders :as orders]
            [shop.web.api.shipments :as shipments]))

(defn init []
  (bff/init)
  (catalog/init)
  (orders/init)
  (shipments/init))
