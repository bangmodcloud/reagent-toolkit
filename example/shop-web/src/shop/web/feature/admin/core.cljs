(ns shop.web.feature.admin.core
  (:require [bangmod.router.core :as router]
            [shop.web.feature.admin.routes :as routes]))

(defn init []
  (router/register-routes routes/routes))
