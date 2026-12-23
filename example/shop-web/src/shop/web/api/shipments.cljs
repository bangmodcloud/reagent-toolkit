(ns shop.web.api.shipments
  (:require [bangmod.http-api.core :refer [defapi]]
            [shop.web.config :as config]))

(defn init []
  (defapi :shipments
    {:base-url config/API_BASE_URL}
    {:dispatch {:method :post :uri "/api/commands/shipment/dispatch"
                :request-format :json :response-format :json}
     :deliver {:method :post :uri "/api/commands/shipment/deliver"
               :request-format :json :response-format :json}}))
