(ns bangmod.form.value-test
  (:require [bangmod.form.value :as value]
            [cljs.test :refer [deftest is testing]]))

(deftest the-stored-value-comes-first-then-the-initial-then-the-default
  (is (= "stored" (value/current {:value "stored" :default-value "default"} "initial")))
  (is (= "initial" (value/current {:value nil :default-value "default"} "initial")))
  (is (= "default" (value/current {:value nil :default-value "default"} nil)))
  (is (nil? (value/current {:value nil :default-value nil} nil)))
  (is (nil? (value/current nil nil))))

(deftest false-is-a-value
  (testing "unticking a box that started ticked"
    (is (false? (value/current {:value false} true))))
  (testing "an initial false under a default of true"
    (is (false? (value/current {:default-value true} false))))
  (testing "a default of false"
    (is (false? (value/current {:default-value false} nil)))))

(deftest an-empty-string-is-a-value
  (is (= "" (value/current {:value "" :default-value "default"} "initial"))))
