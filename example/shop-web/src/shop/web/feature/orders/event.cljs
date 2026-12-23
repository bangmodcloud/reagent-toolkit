(ns shop.web.feature.orders.event
  "`:orders/list` — whether the new-order dialog is open, the placement waiting for its verdict as
   `orders.logic/->pending` has it, and the sentence for the last one that failed."
  (:require [re-frame.core :as rf]
            [shop.web.common.screen :as screen]
            [shop.web.feature.orders.logic :as logic]))

(screen/register! :orders/list [:orders :list] {:ordering? false :pending nil :failure nil})

(rf/reg-event-fx :orders/list-frame
  (fn [{:keys [db]} [_ {:keys [orders]}]]
    (let [pending (get-in db [:orders :list :pending])
          outcome (when pending (logic/placement-outcome pending orders))
          settle #(update-in db [:orders :list] merge {:pending nil} %)]
      (cond
        (:placed outcome)
        {:db (settle {:ordering? false})
         :dispatch [:flash/show "Your order is placed. Pay for it to have it shipped."]}

        (:failed outcome)
        {:db (settle {:failure (logic/failure-text (:failed outcome))})}))))
