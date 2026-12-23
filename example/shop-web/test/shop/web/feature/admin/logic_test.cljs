(ns shop.web.feature.admin.logic-test
  (:require [cljs.test :refer-macros [deftest is]]
            [shop.web.feature.admin.logic :as logic]))

(deftest a-shipment-is-shipped-once-then-delivered-once
  (is (= [nil :ship :deliver nil]
         (map #(logic/next-step {:status "paid" :shipment (when % {:status %})})
              [nil "pending" "dispatched" "delivered"]))))

(deftest both-refusals-of-a-shipment-have-words
  (is (= #{"shipment-already-dispatched" "shipment-not-dispatched"} (set (keys logic/reason->text)))))
