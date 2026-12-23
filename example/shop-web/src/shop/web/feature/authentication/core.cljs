(ns shop.web.feature.authentication.core
  (:require [bangmod.router.core :as router]
            [shop.web.feature.authentication.event]
            [shop.web.feature.authentication.routes :as routes]))

(defn init []
  (router/register-routes routes/routes))
