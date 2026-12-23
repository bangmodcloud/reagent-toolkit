(ns shop.web.api.orders
  (:require [bangmod.http-api.core :refer [defapi]]
            [shop.web.config :as config]))

(defn init []
  (defapi :orders
    {:base-url config/API_BASE_URL}
    {:mine-changes {:method :sse :uri "/api/orders"}
     :one-changes {:method :sse :uri "/api/orders/:id"}
     :all-changes {:method :sse :uri "/api/admin/orders"}
     :place {:method :post :uri "/api/commands/order/place"
             :request-format :json :response-format :json}
     :pay {:method :post :uri "/api/commands/order/pay"
           :request-format :json :response-format :json}
     :cancel {:method :post :uri "/api/commands/order/cancel"
              :request-format :json :response-format :json}}))
