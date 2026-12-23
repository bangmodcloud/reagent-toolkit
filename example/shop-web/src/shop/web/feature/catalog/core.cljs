(ns shop.web.feature.catalog.core
  (:require [bangmod.router.core :as router]
            [shop.web.feature.catalog.event]
            [shop.web.feature.catalog.routes :as routes]))

(defn init []
  (router/register-routes routes/routes))
