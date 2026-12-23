(ns shop.web.common.number-test
  (:require [cljs.test :refer-macros [deftest is]]
            [shop.web.common.number :as number]))

(deftest an-amount-reads-in-units-and-cents
  (is (= ["0.00 USD" "0.05 USD" "12.50 USD" "1000000.00 THB"]
         (map number/money [0 5 1250 100000000] ["USD" "USD" "USD" "THB"])))
  (is (nil? (number/money nil nil)) "an order's total is not known until it is placed"))

(deftest an-amount-is-typed-with-up-to-two-decimals
  (is (= [1200 1250 1250 5 0] (map number/cents ["12" "12.5" " 12.50 " "0.05" "0"])))
  (is (every? nil? (map number/cents ["" nil "12." ".5" "12.505" "1,200" "-1" "abc"]))))

(deftest a-whole-number-is-digits-only
  (is (= [0 7 1000] (map number/whole ["0" " 7 " "1000"])))
  (is (every? nil? (map number/whole ["" nil "1.0" "-1" "1e3" "seven"]))))
