(ns shop.web.feature.orders.view-list
  "My orders, and a new one placed from here."
  (:require [bangmod.form.core :as form]
            [bangmod.http-api.core :as http-api]
            [re-frame.core :as rf]
            [reagent.core :as r]
            [shop.web.common.command :as command]
            [shop.web.common.number :as number]
            [shop.web.component.dialog :as dialog]
            [shop.web.component.form :as form-ui]
            [shop.web.component.live :as live]
            [shop.web.feature.orders.logic :as logic]
            [shop.web.feature.orders.view :as view]
            [shop.web.layout.core :as layout]
            [shop.web.validators :as v]))

(defn- put! [k v]
  (rf/dispatch [:orders/list-set k v]))

(defn- open-dialog! []
  (put! :failure nil)
  (put! :ordering? true))

(defn- new-order-dialog [orders]
  (r/with-let [catalog (http-api/execute :catalog :changes)
               order-form (form/create-form :new-order {:initial-values {:qty "1"}})]
    (let [{:keys [pending failure]} @(rf/subscribe [:orders/list])
          {:keys [stock-items]} (:data @catalog)
          place! (form/create-form-submission order-form [_ values dispatch]
                   (let [placement (logic/->placement values)]
                     (put! :failure nil)
                     (put! :pending (logic/->pending placement orders))
                     (dispatch (.then (command/submit :orders :place {:params placement}
                                                      logic/reason->text)
                                      (fn [refusal]
                                        (when refusal (put! :pending nil))
                                        refusal)))))]
      [dialog/dialog {:title "New order" :on-close #(put! :ordering? false)}
       [:form {:on-submit place! :no-validate true}
        [live/connection catalog]
        [form-ui/field order-form :stock-item-id {:id "new-order-item" :label "Item"
                                                  :control :select
                                                  :options (logic/item-options stock-items)
                                                  :validators [v/required]}]
        [view/placement-fields order-form "new-order"]
        (when failure
          [:p.alert.alert-danger {:role "alert"} failure])
        [form-ui/error order-form]
        [form-ui/submit-button order-form {:label "Place order" :busy-label "Placing…"
                                           :busy? (some? pending)}]]])
    (finally (http-api/unsubscribe! catalog))))

(defn- order-row [{:keys [qty total-cents currency created-at] :as order}]
  [:tr
   [:td [view/order-link order]]
   [:td [view/product order]]
   [:td.text-end qty]
   [:td.text-end (number/money total-cents currency)]
   [:td (logic/local-time created-at)]
   [:td
    [view/stage-badge order]
    (when-let [note (logic/closing-note order)]
      [:p.shop-muted note])]])

(defn- order-table [orders]
  [:div.table-responsive
   [:table.table.shop-table
    [:thead
     [:tr [:th "Order"] [:th "Item"] [:th.text-end "Quantity"] [:th.text-end "Total"]
      [:th "Ordered"] [:th "Status"]]]
    [:tbody
     (for [order orders]
       ^{:key (:order-id order)} [order-row order])]]])

(defn- my-orders []
  (r/with-let [changes (http-api/execute :orders :mine-changes
                                         {:on-message #(rf/dispatch [:orders/list-frame %])})]
    (let [{:keys [ordering?]} @(rf/subscribe [:orders/list])
          {:keys [orders]} (:data @changes)]
      [:<>
       [:header.shop-page-header
        [:h1 "My orders"]
        [:button.btn.btn-primary {:type "button" :disabled (nil? orders) :on-click open-dialog!}
         "New order"]]
       [live/connection changes]
       (cond
         (nil? orders) [live/loading]
         (empty? orders) [:p.shop-empty "You have not ordered anything yet."]
         :else [order-table orders])
       (when ordering?
         [new-order-dialog orders])])
    (finally (http-api/unsubscribe! changes)
             (rf/dispatch [:orders/list-reset]))))

(def page (layout/app-page my-orders))
