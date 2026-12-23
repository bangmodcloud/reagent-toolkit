(ns shop.web.api.catalog
  (:require [bangmod.http-api.core :refer [defapi]]
            [shop.web.config :as config]))

(defn init []
  (defapi :catalog
    {:base-url config/API_BASE_URL}
    {:changes {:method :sse :uri "/api/stock-items"}
     :create {:method :post :uri "/api/commands/stock-item/create"
              :request-format :json :response-format :json}
     :restock {:method :post :uri "/api/commands/stock-item/restock"
               :request-format :json :response-format :json}}))
