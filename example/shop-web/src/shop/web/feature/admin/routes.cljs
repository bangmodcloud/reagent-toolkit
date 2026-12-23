(ns shop.web.feature.admin.routes
  (:require [re-frame.core :as rf]
            [shop.web.feature.admin.view-orders :as orders]
            [shop.web.feature.not-found.view :as not-found]))

(defn- admin-only [page]
  (fn []
    (if @(rf/subscribe [:auth/admin?])
      [page]
      [not-found/not-found-panel])))

(def routes
  ["" {"/admin/orders" [:admin-orders (admin-only orders/page)]}])
