(ns shop.web.feature.orders.view
  "What more than one screen shows of an order."
  (:require [bangmod.router.core :as router]
            [shop.web.component.form :as form-ui]
            [shop.web.feature.orders.logic :as logic]
            [shop.web.validators :as v]))

(defn stage-badge [order]
  (let [stage (logic/stage order)]
    [:span.badge.shop-stage {:class (str "shop-stage-" (name stage))}
     (logic/stage->label stage)]))

(defn order-link [{:keys [order-id]}]
  [:a {:href (router/url-for :order-detail :id order-id)} (logic/order-number order-id)])

(defn product
  "The product's name and SKU, or its id until they are known."
  [{:keys [product-name product-sku stock-item-id]}]
  [:<>
   [:span (or product-name stock-item-id)]
   (when product-sku
     [:span.shop-muted product-sku])])

(defn placement-fields
  "How many, and where to: the fields every order form has. `id-prefix` keeps their ids apart."
  [order-form id-prefix]
  [:<>
   [form-ui/field order-form :qty {:id (str id-prefix "-qty") :label "Quantity"
                                   :input-mode "numeric"
                                   :validators [v/required (v/whole-between 1 1000)]}]
   [form-ui/field order-form :shipping-address {:id (str id-prefix "-address")
                                                :label "Shipping address"
                                                :control :textarea :rows 3
                                                :auto-complete "street-address"
                                                :validators [v/required (v/length-between 1 500)]}]])
