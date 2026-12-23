(ns shop.web.feature.catalog.logic
  (:require [clojure.string :as str]
            [shop.web.common.number :as number]))

(def ^:private few 5)

(defn availability
  "How many units are left, in words."
  [available]
  (cond
    (zero? available) "Sold out"
    (<= available few) (str "Only " available " left")
    :else (str available " in stock")))

(defn ->stock-item
  "The new-item form's values as the `create` command's body."
  [{:keys [sku name price currency initial-qty]}]
  {:sku (str/trim sku)
   :name (str/trim name)
   :price-cents (number/cents price)
   :currency (str/upper-case (str/trim currency))
   :initial-qty (number/whole initial-qty)})
