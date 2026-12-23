(ns shop.web.feature.catalog.logic-test
  (:require [cljs.test :refer-macros [deftest is]]
            [shop.web.feature.catalog.logic :as logic]))

(deftest the-last-few-units-are-counted-down
  (is (= ["Sold out" "Only 1 left" "Only 5 left" "6 in stock"]
         (map logic/availability [0 1 5 6]))))

(deftest a-new-item-goes-out-in-the-server-s-units
  (is (= {:sku "MUG-02" :name "Blue mug" :price-cents 1250 :currency "USD" :initial-qty 40}
         (logic/->stock-item {:sku " MUG-02" :name "Blue mug " :price "12.5" :currency "usd"
                              :initial-qty "40"}))))
