(ns shop.web.feature.admin.view-orders
  "Every customer's orders, and the two commands that move a shipment."
  (:require [bangmod.form.core :as form]
            [bangmod.http-api.core :as http-api]
            [clojure.string :as str]
            [reagent.core :as r]
            [shop.web.common.command :as command]
            [shop.web.common.number :as number]
            [shop.web.component.form :as form-ui]
            [shop.web.component.live :as live]
            [shop.web.feature.admin.logic :as logic]
            [shop.web.feature.orders.view :as orders-view]
            [shop.web.layout.core :as layout]
            [shop.web.validators :as v]))

(defn- ship-form [shipment-id]
  (r/with-let [form-id (str "ship-" shipment-id)
               shipment-form (form/create-form form-id)
               ship! (form/create-form-submission shipment-form [_ {:keys [tracking-number]} dispatch]
                       (dispatch (command/submit :shipments :dispatch
                                                 {:params {:shipment-id shipment-id
                                                           :tracking-number (str/trim tracking-number)}}
                                                 logic/reason->text)))]
    [:form.shop-ship {:on-submit ship! :no-validate true}
     [form-ui/field shipment-form :tracking-number {:id form-id :label "Tracking number"
                                                    :validators [v/required (v/length-between 1 100)]}]
     [form-ui/submit-button shipment-form {:label "Ship" :busy-label "Shipping…"
                                           :kind "btn-primary btn-sm"}]
     [form-ui/error shipment-form]]))

(defn- deliver-button [shipment-id]
  (r/with-let [deliver-form (form/create-form (str "deliver-" shipment-id))
               deliver! (form/create-form-submission deliver-form [_ _ dispatch]
                          (dispatch (command/submit :shipments :deliver
                                                    {:params {:shipment-id shipment-id}}
                                                    logic/reason->text)))]
    [form-ui/action deliver-form deliver! {:label "Mark delivered" :busy-label "Saving…"
                                           :kind "btn-outline-primary btn-sm"}]))

(defn- order-row [{:keys [customer-id qty total-cents currency]
                   {:keys [shipment-id tracking-number]} :shipment
                   :as order}]
  [:tr
   [:td [orders-view/order-link order]]
   [:td [:span.shop-id customer-id]]
   [:td [orders-view/product order]]
   [:td.text-end qty]
   [:td.text-end (number/money total-cents currency)]
   [:td [orders-view/stage-badge order]]
   [:td
    (when tracking-number
      [:p tracking-number])
    (case (logic/next-step order)
      :ship [ship-form shipment-id]
      :deliver [deliver-button shipment-id]
      nil)]])

(defn- all-orders []
  (r/with-let [changes (http-api/execute :orders :all-changes)]
    (let [{:keys [orders]} (:data @changes)]
      [:<>
       [:header.shop-page-header
        [:h1 "All orders"]]
       [live/connection changes]
       (cond
         (nil? orders) [live/loading]
         (empty? orders) [:p.shop-empty "Nobody has ordered anything yet."]
         :else [:div.table-responsive
                [:table.table.shop-table
                 [:thead
                  [:tr [:th "Order"] [:th "Customer"] [:th "Item"] [:th.text-end "Quantity"]
                   [:th.text-end "Total"] [:th "Status"] [:th "Shipment"]]]
                 [:tbody
                  (for [order orders]
                    ^{:key (:order-id order)} [order-row order])]]])])
    (finally (http-api/unsubscribe! changes))))

(def page (layout/app-page all-orders))
