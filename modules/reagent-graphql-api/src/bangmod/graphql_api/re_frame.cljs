(ns bangmod.graphql-api.re-frame
  (:require [re-frame.core :as rf]))

(defn integrate
  [{:keys [data-atom id-data-atom]}]
  (rf/reg-event-fx
    ::_graphql-api-update-state
    (fn [{:keys [db]} [_ state k]]
      {:db (-> db
               (assoc-in [:_graphql-api (or k :data)] state))}))
  ;; Seeded with whatever is already there, so that both keys exist from init and not from the
  ;; first response.
  (doseq [[k state] {:data data-atom :by-id id-data-atom}
          :when state]
    (add-watch state :graphql-api-data-re-frame
               (fn [_ _ _ new-data-state]
                 (rf/dispatch [::_graphql-api-update-state new-data-state k])))
    (rf/dispatch-sync [::_graphql-api-update-state @state k])))
