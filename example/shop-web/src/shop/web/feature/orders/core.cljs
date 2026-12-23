(ns shop.web.feature.orders.core
  (:require [bangmod.router.core :as router]
            [shop.web.feature.orders.event]
            [shop.web.feature.orders.routes :as routes]))

(defn init []
  (router/register-routes routes/routes))
