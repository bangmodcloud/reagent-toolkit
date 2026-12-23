(ns shop.web.component.flash
  "One message across screens: it outlives the navigation that follows what it reports."
  (:require [re-frame.core :as rf]
            [reagent.core :as r]))

(def ^:private shown-for-ms 6000)

(rf/reg-event-db :flash/show
  (fn [db [_ message]] (assoc db :flash message)))

(rf/reg-event-db :flash/clear
  (fn [db _] (dissoc db :flash)))

(rf/reg-sub :flash/current
  (fn [db _] (:flash db)))

(defn- fading-message []
  (r/with-let [timer (js/setTimeout #(rf/dispatch [:flash/clear]) shown-for-ms)]
    [:div.shop-flash.alert.alert-success {:role "status"}
     [:span @(rf/subscribe [:flash/current])]
     [:button.btn-close {:type "button"
                         :aria-label "Dismiss"
                         :on-click #(rf/dispatch [:flash/clear])}]]
    (finally (js/clearTimeout timer))))

(defn toast
  "The current message, if any, until it is dismissed or has been up for a few seconds."
  []
  (when-let [message @(rf/subscribe [:flash/current])]
    ^{:key message} [fading-message]))
