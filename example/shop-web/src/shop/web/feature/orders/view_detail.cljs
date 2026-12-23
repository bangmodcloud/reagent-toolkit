(ns shop.web.feature.orders.view-detail
  "One order, from the stock check to the door."
  (:require [bangmod.form.core :as form]
            [bangmod.http-api.core :as http-api]
            [bangmod.router.core :as router]
            [reagent.core :as r]
            [shop.web.common.command :as command]
            [shop.web.common.number :as number]
            [shop.web.common.stream :as stream]
            [shop.web.component.form :as form-ui]
            [shop.web.component.live :as live]
            [shop.web.feature.orders.logic :as logic]
            [shop.web.feature.orders.view :as view]
            [shop.web.layout.core :as layout]))

(defn- pay-button [order-id]
  (r/with-let [pay-form (form/create-form :pay-order)
               pay! (form/create-form-submission pay-form [_ _ dispatch]
                      (dispatch (command/submit :orders :pay {:params {:order-id order-id}}
                                                logic/reason->text)))]
    [form-ui/action pay-form pay! {:label "Pay" :busy-label "Paying…"}]))

(defn- cancel-button [order-id]
  (r/with-let [cancel-form (form/create-form :cancel-order)
               cancel! (form/create-form-submission cancel-form [_ _ dispatch]
                         (dispatch (command/submit :orders :cancel {:params {:order-id order-id}}
                                                   logic/reason->text)))]
    [form-ui/action cancel-form cancel! {:label "Cancel order" :busy-label "Cancelling…"
                                         :kind "btn-outline-danger"}]))

(defn- facts [& rows]
  [:dl.shop-facts
   (for [[label value] rows :when value]
     ^{:key label} [:div [:dt label] [:dd value]])])

(defn- order-view [{:keys [order-id qty unit-price-cents total-cents currency payment-status
                           shipment created-at] :as order}]
  [:<>
   [:header.shop-page-header
    [:h1 "Order " (logic/order-number order-id)]
    [view/stage-badge order]]
   (when-let [note (logic/closing-note order)]
     [:p.alert.alert-warning note])
   [:section.shop-card
    [facts
     ["Item" [view/product order]]
     ["Quantity" qty]
     ["Price each" (number/money unit-price-cents currency)]
     ["Total" (number/money total-cents currency)]
     ["Ordered" (logic/local-time created-at)]]]
   (when (some? total-cents)
     [:section.shop-card
      [:h2 "Payment"]
      [facts ["Status" (logic/payment->label payment-status)]]
      (when (logic/payable? order)
        [pay-button order-id])
      (when (logic/cancellable? order)
        [cancel-button order-id])])
   (when shipment
     [:section.shop-card
      [:h2 "Shipment"]
      [facts
       ["Status" (logic/shipment->label (:status shipment))]
       ["Tracking number" (:tracking-number shipment)]]])])

(defn- order-panel [order-id]
  (r/with-let [changes (http-api/execute :orders :one-changes {:path-params {:id order-id}})]
    (let [order (:data @changes)]
      [:<>
       [:p [:a {:href (router/url-for :orders)} "← My orders"]]
       (cond
         order [:<> [live/connection changes] [order-view order]]
         (stream/not-found? changes) [:p.shop-empty "There is no such order."]
         :else [:<> [live/connection changes] [live/loading]])])
    (finally (http-api/unsubscribe! changes))))

(defn- routed-order []
  (when-let [order-id (:id @router/atom-params)]
    ^{:key order-id} [order-panel order-id]))

(def page (layout/app-page routed-order))
