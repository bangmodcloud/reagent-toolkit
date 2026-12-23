(ns shop.web.common.number
  "Numbers as people type and read them. Amounts travel in cents."
  (:require [clojure.string :as str]))

(defn- parse [digits]
  #?(:clj (parse-long digits)
     :cljs (js/parseInt digits 10)))

(defn whole
  "The whole number in `text`, or nil when it is anything else."
  [text]
  (some-> (re-matches #"\d{1,9}" (str/trim (str text))) parse))

(defn cents
  "The cents in an amount typed as `12`, `12.5` or `12.50`, or nil when it is anything else."
  [text]
  (when-let [[_ units fraction] (re-matches #"(\d{1,9})(?:\.(\d{1,2}))?" (str/trim (str text)))]
    (+ (* 100 (parse units))
       (parse (subs (str fraction "00") 0 2)))))

(defn money
  "`1250` and `USD` as `12.50 USD`; nil for an amount not known yet."
  [amount-cents currency]
  (when (some? amount-cents)
    (let [fraction (rem amount-cents 100)]
      (str (quot amount-cents 100) "." (when (< fraction 10) "0") fraction " " currency))))
