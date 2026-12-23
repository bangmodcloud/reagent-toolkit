(ns shop.web.api.bff
  "The session: the only calls that carry the cookie, and the only ones whose success is a bare
   `{accessToken expiresIn}` outside the envelope `api.response` reads."
  (:require [bangmod.http-api.core :refer [defapi]]
            [shop.web.config :as config]))

(defn- session-call [uri]
  {:method :post
   :uri uri
   :request-format :json
   :response-format :json
   :with-credentials true})

(defn init []
  (defapi :bff
    {:base-url config/API_BASE_URL}
    {:login (session-call "/api/bff/login")
     :logout (session-call "/api/bff/logout")
     :refresh (session-call "/api/bff/refresh")
     :register (session-call "/api/commands/signup/register")}))
