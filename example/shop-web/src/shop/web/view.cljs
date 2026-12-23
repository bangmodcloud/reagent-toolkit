(ns shop.web.view
  (:require [bangmod.router.core :as router]
            [bangmod.router.views :as router-views]
            [re-frame.core :as rf]
            [shop.web.component.live :as live]
            [shop.web.feature.authentication.view :as auth-view]))

(def ^:private pre-session-routes #{:login})

(defn shop-app
  "The screen for the current address, once it is known who is asking. The front door does not wait."
  []
  (cond
    (or @(rf/subscribe [:auth/initialized?])
        (pre-session-routes @router/atom-matched-route))
    [router-views/matched-route-panel]

    @(rf/subscribe [:auth/unanswered?])
    [:main.shop-door
     [:h1 "Shop"]
     [auth-view/session-unanswered]]

    :else
    [live/loading]))
