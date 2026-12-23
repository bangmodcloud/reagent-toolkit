(ns shop.web.feature.orders.event-test
  "A placement answered 202, settled by the frames that follow."
  (:require [cljs.test :refer-macros [async deftest is testing use-fixtures]]
            [re-frame.core :as rf]
            [shop.web.component.flash]
            [shop.web.feature.orders.event]))

(rf/reg-sub ::app-db (fn [db _] db))

(def ^:private restore-re-frame! (atom nil))

(use-fixtures :each {:before #(reset! restore-re-frame! (rf/make-restore-fn))
                     :after #(@restore-re-frame!)})

(defn- screen []
  @(rf/subscribe [:orders/list]))

(defn- send-placement! []
  (rf/dispatch-sync [:orders/list-set :ordering? true])
  (rf/dispatch-sync [:orders/list-set :pending {:stock-item-id "item-mug" :qty 2 :known-order-ids #{}}]))

(defn- frame! [status & [reason]]
  (rf/dispatch-sync [:orders/list-frame {:orders [{:order-id "o-1" :stock-item-id "item-mug" :qty 2
                                                   :status status :failure-reason reason}]}]))

(deftest a-placed-order-closes-the-dialog-and-says-so
  (async done
    (send-placement!)
    (frame! "pending")
    (is (= [true "item-mug"] ((juxt :ordering? (comp :stock-item-id :pending)) (screen)))
        "the stock is still being checked")
    (frame! "placed")
    (is (= {:ordering? false :pending nil :failure nil} (screen)))
    (js/setTimeout (fn []
                     (is (string? @(rf/subscribe [:flash/current])))
                     (done))
                   20)))

(deftest a-failed-order-keeps-the-dialog-open-with-the-reason
  (send-placement!)
  (frame! "failed" "out-of-stock")
  (is (= {:ordering? true :pending nil :failure "There is not enough stock for this order."} (screen))))

(deftest a-frame-nobody-waits-for-changes-nothing-and-is-not-kept
  (let [before @(rf/subscribe [::app-db])]
    (frame! "placed")
    (is (= before @(rf/subscribe [::app-db]))))
  (testing "nor does one that settles something leave its orders behind"
    (send-placement!)
    (frame! "failed" "out-of-stock")
    (is (= #{:ordering? :pending :failure} (set (keys (screen)))))))
