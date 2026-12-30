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

(deftest a-reset-clears-what-the-user-did
  (is (= {:name {:default-value "" :value nil :error nil :touched false}
          :seen {:default-value nil :value nil :error nil :touched false}}
         (value/reset-fields {:name {:default-value "" :value "typed" :error "Too short" :touched true}
                              :seen {:default-value nil :value nil :error "Required" :touched false}}
                             {:name [] :seen []}
                             {}))))

(deftest a-reset-field-shows-its-initial-value-else-its-default
  (let [{:keys [name]} (value/reset-fields {:name {:default-value "default" :value false :touched true}}
                                           {:name []}
                                           {})]
    (is (= "initial" (value/current name "initial")))
    (is (= "default" (value/current name nil)))))

(deftest a-reset-keeps-registered-fields-only
  (testing "a value stored under a name that was never registered"
    (is (= [:name] (keys (value/reset-fields {:name  {:value "typed" :touched true}
                                              :extra {:value 1 :touched true}}
                                             {:name []}
                                             {})))))
  (testing "a form without fields"
    (is (= {} (value/reset-fields {} {} {})))))

(deftest a-reset-leaves-a-group-or-array-connected
  (let [a-value (atom [{:title "A"}])]
    (is (= {:items {:default-value nil :value a-value :error nil :touched true}}
           (value/reset-fields {:items {:default-value nil :value a-value :error "Required" :touched true}}
                               {:items []}
                               {:items (fn [])})))))
