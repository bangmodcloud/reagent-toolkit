(ns shop.web.core
  (:require ["react" :as react]
            [bangmod.http-api.core :as http-api]
            [bangmod.router.core :as router]
            [re-frame.core :as rf]
            [reagent.dom.client :as rdc]
            [shop.web.api.core :as api]
            [shop.web.feature.admin.core :as admin-feature]
            [shop.web.feature.authentication.core :as authentication-feature]
            [shop.web.feature.authentication.event :as auth]
            [shop.web.feature.catalog.core :as catalog-feature]
            [shop.web.feature.not-found.view :as not-found]
            [shop.web.feature.orders.core :as orders-feature]
            [shop.web.view :as view]))

(defonce ^:private root
  (delay (rdc/create-root (js/document.getElementById "app"))))

(defn ^:dev/after-load mount-root []
  (rf/clear-subscription-cache!)
  (rdc/render @root [:> react/StrictMode [view/shop-app]]))

(defn init
  "Starts the app. Each step needs the ones before it: endpoints, the token on every request, the
   routes, the router, the session check, the first render."
  []
  (api/init)
  (http-api/init)
  (http-api/set-auth-token-provider! (fn [] @auth/access-token))
  (authentication-feature/init)
  (catalog-feature/init)
  (orders-feature/init)
  (admin-feature/init)
  (router/start! {:default-component not-found/not-found-panel})
  (auth/init)
  (mount-root))
