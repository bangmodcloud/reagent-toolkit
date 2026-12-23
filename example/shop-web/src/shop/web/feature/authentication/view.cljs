(ns shop.web.feature.authentication.view
  (:require [bangmod.form.core :as form]
            [reagent.core :as r]
            [shop.web.component.form :as form-ui]
            [shop.web.feature.authentication.event :as auth]))

(defn session-unanswered
  "Shown while nobody knows whether there is a session, because the server did not say."
  []
  (r/with-let [check (form/create-form :session-check)
               check! (form/create-form-submission check [_ _ dispatch]
                        (dispatch (auth/check-session!)))]
    [:<>
     [:p {:role "status"} "The shop did not answer."]
     [form-ui/action check check! {:label "Try again" :busy-label "Trying…"}]]))
