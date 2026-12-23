(ns shop.web.validators
  "Field validators for `bangmod.form`: the value → an error sentence, or nil. The limits are the
   ones shop-api enforces. All but `required` let an empty value pass."
  (:require [clojure.string :as str]
            [shop.web.common.number :as number]))

(defn required [value]
  (when (str/blank? (str value))
    "This field is required."))

(defn- unless-blank [valid? message]
  (fn [value]
    (when-not (or (str/blank? (str value)) (valid? value))
      message)))

(defn length-between [shortest longest]
  (unless-blank #(<= shortest (count (str %)) longest)
                (if (= 1 shortest)
                  (str "Use at most " longest " characters.")
                  (str "Use " shortest " to " longest " characters."))))

(defn whole-between [least most]
  (unless-blank #(some-> (number/whole %) (as-> n (<= least n most)))
                (str "Enter a whole number from " least " to " most ".")))

(def email
  (unless-blank #(re-matches #"[^@\s]+@[^@\s]+\.[^@\s]+" (str/trim (str %)))
                "Enter an email address such as you@example.com."))

(def price
  (unless-blank #(some-> (number/cents %) (as-> c (<= 1 c 100000000)))
                "Enter a price such as 12.50."))

(def currency
  (unless-blank #(re-matches #"[A-Za-z]{3}" (str/trim (str %)))
                "Enter a three-letter currency code such as USD."))
