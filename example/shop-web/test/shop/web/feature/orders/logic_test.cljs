(ns shop.web.feature.orders.logic-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [clojure.string :as str]
            [shop.web.feature.orders.logic :as logic]))

(defn- order [& {:as fields}]
  (merge {:order-id "o-new" :stock-item-id "item-mug" :qty 2 :status "pending"} fields))

(def ^:private earlier
  (order :order-id "o-earlier" :status "placed"))

(deftest an-item-is-chosen-by-name-and-price
  (is (= [["" "Loading…"]] (logic/item-options nil)))
  (is (= [["" "Choose an item"]] (logic/item-options [])))
  (is (= [["" "Choose an item"] ["item-mug" "Mug — 12.50 USD"]]
         (logic/item-options [{:stock-item-id "item-mug" :name "Mug" :price-cents 1250 :currency "USD"}]))))

(deftest a-placement-is-settled-by-the-row-that-was-not-there-before
  (let [placement (logic/->placement {:stock-item-id "item-mug" :qty "2" :shipping-address " 1 Main Street "})
        pending (logic/->pending placement [earlier])
        outcome #(logic/placement-outcome pending %)]
    (is (= {:stock-item-id "item-mug" :qty 2 :shipping-address "1 Main Street"} placement))
    (testing "undecided: its row has not arrived, or the stock is still being checked"
      (is (nil? (outcome [])))
      (is (nil? (outcome [earlier])) "the same thing ordered before is not the answer")
      (is (nil? (outcome [(order) earlier]))))
    (testing "decided"
      (is (= {:placed "o-new"} (outcome [(order :status "placed") earlier])))
      (is (= {:failed "out-of-stock"}
             (outcome [(order :status "failed" :failure-reason "out-of-stock") earlier]))))
    (testing "placed, and already past it when the frame arrived"
      (is (= {:placed "o-new"} (outcome [(order :status "cancelled") earlier]))))
    (testing "another order of mine says nothing about this one"
      (is (nil? (outcome [(order :order-id "o-tote" :stock-item-id "item-tote" :status "placed")
                          (order :order-id "o-three" :qty 3 :status "failed")
                          earlier]))))))

(deftest what-is-remembered-of-a-placement-leaves-the-address-out
  (is (= {:stock-item-id "item-mug" :qty 2 :known-order-ids #{"o-earlier"}}
         (logic/->pending {:stock-item-id "item-mug" :qty 2 :shipping-address "1 Main Street"} [earlier]))))

(deftest one-map-words-a-refusal-now-and-a-failure-later
  (testing "every reason shop-api gives for an order"
    (is (= #{"out-of-stock" "item-not-found" "order-not-placed" "order-already-paid" "order-cancelled"
             "payment-already-authorised"}
           (set (keys logic/reason->text)))))
  (is (= (logic/reason->text "out-of-stock")
         (logic/failure-text "out-of-stock")
         (logic/closing-note (order :status "failed" :failure-reason "out-of-stock"))))
  (is (= "This order could not be placed." (logic/failure-text "a-rule-added-later"))))

(deftest an-order-that-ended-says-why
  (is (str/includes? (logic/closing-note (order :status "cancelled" :cancel-reason "payment-timeout"))
                     "not paid in time"))
  (is (str/includes? (logic/closing-note (order :status "cancelled" :cancel-reason "customer-cancelled"))
                     "customer"))
  (is (every? nil? (map #(logic/closing-note (order :status %)) ["pending" "placed" "paid" "shipped"]))))

(deftest a-shipment-under-way-tells-the-stage-before-the-order-does
  (is (= [:paid :shipped :delivered]
         (map #(logic/stage (order :status "paid" :shipment {:status %}))
              ["pending" "dispatched" "delivered"])))
  (is (= [:shipped :delivered]
         (map #(logic/stage (order :status "shipped" :shipment {:status %}))
              ["dispatched" "delivered"])))
  (testing "every stage, payment status and shipment status has words"
    (is (every? (comp string? logic/stage->label logic/stage)
                (map #(order :status %) ["pending" "placed" "failed" "paid" "shipped" "cancelled"])))
    (is (every? string? (map logic/payment->label [nil "authorised" "captured" "voided"])))
    (is (every? string? (map logic/shipment->label ["pending" "dispatched" "delivered"])))))

(deftest an-order-is-paid-once-and-cancelled-until-the-money-is-taken
  (let [actions (juxt logic/payable? logic/cancellable?)]
    (is (= [true true] (actions (order :status "placed"))))
    (is (= [false true] (actions (order :status "placed" :payment-status "authorised"))))
    (is (= [false false] (actions (order :status "placed" :payment-status "captured"))))
    (doseq [status ["pending" "failed" "paid" "shipped" "cancelled"]]
      (is (= [false false] (actions (order :status status))) status))))

(deftest an-order-number-is-short-enough-to-read-out
  (is (= "#3F2A9C1B" (logic/order-number "3f2a9c1b-0000-4000-8000-000000000000")))
  (is (= "#O-1" (logic/order-number "o-1"))))
