(ns shop.web.validators-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [shop.web.validators :as v]))

(defn- passes [validator values]
  (filter #(nil? (validator %)) values))

(deftest only-required-minds-an-empty-value
  (is (= ["a"] (passes v/required [nil "" "  " "a"])))
  (doseq [validator [v/email v/price v/currency (v/length-between 8 200) (v/whole-between 1 10)]]
    (is (= [nil "" " "] (passes validator [nil "" " "])))))

(deftest each-limit-is-the-server-s
  (testing "a password of 8 to 200 characters"
    (is (= ["12345678"] (passes (v/length-between 8 200) ["1234567" "12345678" (apply str (repeat 201 "x"))]))))
  (testing "an order of 1 to 1000 units"
    (is (= ["1" " 12 " "1000"] (passes (v/whole-between 1 1000) ["0" "1" " 12 " "1000" "1001" "1.5" "-1" "two"]))))
  (testing "a price of at least one cent"
    (is (= ["0.01" "12" "12.5" "1000000"]
           (passes v/price ["0" "0.00" "0.01" "12" "12.5" "12.505" "1000000" "1000000.01" "free"]))))
  (testing "a currency of three letters"
    (is (= ["USD" "thb"] (passes v/currency ["USD" "thb" "US" "USDT" "12A"])))))

(deftest an-email-has-a-name-and-a-dotted-domain
  (is (= ["a@example.com" " a@example.com "]
         (passes v/email ["a@example.com" " a@example.com " "a@example" "@example.com" "a b@example.com"]))))

(deftest a-refusal-says-what-to-type
  (is (= "Use 8 to 200 characters." ((v/length-between 8 200) "short")))
  (is (= "Use at most 3 characters." ((v/length-between 1 3) "long")))
  (is (= "Enter a whole number from 1 to 1000." ((v/whole-between 1 1000) "0"))))
