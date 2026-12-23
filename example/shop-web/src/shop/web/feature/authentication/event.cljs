(ns shop.web.feature.authentication.event
  "Who is signed in, the token every request carries, and the two requests nobody clicks: the
   session check at boot and the reload of a token gone stale."
  (:require ["jwt-decode" :refer [jwtDecode]]
            [bangmod.http-api.core :as http-api]
            [bangmod.router.core :as router]
            [clojure.core.async :as a]
            [re-frame.core :as rf]
            [shop.web.api.response :as response]
            [shop.web.common.command :as command]
            [shop.web.common.screen :as screen]
            [shop.web.feature.authentication.logic :as logic]))

(defonce access-token (atom nil))
(defonce ^:private pending-destination (atom nil))

(screen/register! :auth/login [:auth :login] {:tab :sign-in})

(rf/reg-event-db :auth/set-user
  (fn [db [_ user]] (assoc-in db [:auth :user] user)))

(rf/reg-event-db :auth/set-initialized
  (fn [db _] (assoc-in db [:auth :initialized?] true)))

(rf/reg-event-db :auth/set-unanswered
  (fn [db _] (assoc-in db [:auth :unanswered?] true)))

(rf/reg-sub :auth/user
  (fn [db _] (get-in db [:auth :user])))

(rf/reg-sub :auth/admin?
  :<- [:auth/user]
  (fn [user _] (logic/admin? user)))

(rf/reg-sub :auth/initialized?
  (fn [db _] (get-in db [:auth :initialized?] false)))

(rf/reg-sub :auth/unanswered?
  (fn [db _] (get-in db [:auth :unanswered?] false)))

(defn- decode-user [token]
  (try
    (js->clj (jwtDecode token) :keywordize-keys true)
    (catch :default _ nil)))

(defn accept-token!
  "Signs in with the token in a session call's result → the user it names, or nil when the call
   failed and nothing changed."
  [res]
  (when-let [user (when (:success? res) (decode-user (get-in res [:data :accessToken])))]
    (reset! access-token (get-in res [:data :accessToken]))
    (rf/dispatch [:auth/set-user user])
    user))

(defn- forget-token! []
  (reset! access-token nil)
  (rf/dispatch [:auth/set-user nil]))

(defn navigate-after-login!
  "To the screen the person was sent away from, or to the catalog."
  []
  (let [[destination _] (reset-vals! pending-destination nil)]
    (router/navigate! (if destination
                        (apply router/url-for (logic/url-args destination))
                        :catalog))))

(defn after-logout! []
  (forget-token!)
  (router/navigate! :login))

(defn- current-route []
  (router/match-path (str js/window.location.pathname js/window.location.search)))

(defn- session-expired! []
  (forget-token!)
  (let [route (current-route)]
    (when (and route (not= :login (:handler route)))
      (reset! pending-destination route)
      (router/navigate! :login))))

(defn- reload-token! []
  (a/go
    (accept-token! (a/<! (command/request-ch :bff :refresh)))
    true))

(defn- learn-session! [res]
  (let [user (accept-token! res)]
    (when (and user (= :login (:handler (current-route))))
      (navigate-after-login!))
    (rf/dispatch (if (or user (response/unauthorized? res))
                   [:auth/set-initialized]
                   [:auth/set-unanswered]))
    nil))

(defn check-session!
  "Asks the server whether there is a session → a promise of nil, whatever the answer. No answer is
   not a refusal: the person is neither signed in nor sent to the login screen."
  []
  (.then (command/request :bff :refresh) learn-session!))

(defn init
  "Hooks the session into the HTTP layer and asks the server whether there is one. Runs once, after
   the router has started."
  []
  (http-api/set-token-stale-handler! reload-token!)
  (http-api/set-unauthorized-handler! (fn [_] (session-expired!)))
  (check-session!))
