(ns shop.web.feature.orders.logic
  "What an order's row means to the person looking at it, and what became of one just sent."
  (:require [clojure.string :as str]
            [shop.web.common.number :as number]))

(def reason->text
  "The sentence for each rule that can refuse an order, at once in a 422 or later on its row."
  {"out-of-stock" "There is not enough stock for this order."
   "item-not-found" "This item is no longer in the catalog."
   "order-not-placed" "Only an order awaiting payment can be paid or cancelled."
   "order-already-paid" "This order is already paid, so it can no longer be cancelled."
   "order-cancelled" "This order was cancelled, so it can no longer be paid."
   "payment-already-authorised" "The payment for this order is already under way."})

(def ^:private cancel-reason->text
  {"customer-cancelled" "The customer cancelled this order."
   "payment-timeout" "This order was cancelled because it was not paid in time."})

(defn failure-text
  "The sentence for a placement that failed for `reason`."
  [reason]
  (get reason->text reason "This order could not be placed."))

(defn closing-note
  "Why an order ended without being shipped; nil for one that did not."
  [{:keys [status failure-reason cancel-reason]}]
  (case status
    "failed" (failure-text failure-reason)
    "cancelled" (get cancel-reason->text cancel-reason "This order was cancelled.")
    nil))

(defn stage
  "Where the order is, as one of the keys of `stage->label`. A shipment under way says it first: the
   order's own status follows a moment later, and never says that it was delivered."
  [{:keys [status shipment]}]
  (case (:status shipment)
    "delivered" :delivered
    "dispatched" :shipped
    (keyword status)))

(def stage->label
  {:pending "Checking stock"
   :placed "Awaiting payment"
   :failed "Not placed"
   :paid "Paid"
   :shipped "On its way"
   :delivered "Delivered"
   :cancelled "Cancelled"})

(def payment->label
  "By `payment-status`, nil being an order nobody has paid for yet."
  {nil "Not paid"
   "authorised" "Being processed"
   "captured" "Paid"
   "voided" "Released, nothing was charged"})

(def shipment->label
  {"pending" "Being packed"
   "dispatched" "On its way"
   "delivered" "Delivered"})

(defn payable? [{:keys [status payment-status]}]
  (and (= "placed" status) (nil? payment-status)))

(defn cancellable? [{:keys [status payment-status]}]
  (and (= "placed" status) (not= "captured" payment-status)))

(defn order-number
  "The short form of an order's id that people read out."
  [order-id]
  (str "#" (str/upper-case (subs order-id 0 (min 8 (count order-id))))))

(defn local-time
  "An instant as the reader's own clock shows it."
  [instant]
  #?(:clj instant
     :cljs (.toLocaleString (js/Date. instant) js/undefined
                            #js {:dateStyle "medium" :timeStyle "short"})))

(defn item-options
  "The catalog as a select's `[value label]` pairs, a prompt first; `stock-items` is nil until the
   catalog has arrived."
  [stock-items]
  (into [["" (if stock-items "Choose an item" "Loading…")]]
        (for [{:keys [stock-item-id name price-cents currency]} stock-items]
          [stock-item-id (str name " — " (number/money price-cents currency))])))

(defn ->placement
  "The order form's values as the `place` command's body."
  [{:keys [stock-item-id qty shipping-address]}]
  {:stock-item-id stock-item-id
   :qty (number/whole qty)
   :shipping-address (str/trim shipping-address)})

(defn ->pending
  "What to remember of a placement before it is sent. The server picks the order's id, so its row is
   known by not being among `orders`, the rows there already."
  [{:keys [stock-item-id qty]} orders]
  {:stock-item-id stock-item-id
   :qty qty
   :known-order-ids (into #{} (map :order-id) orders)})

(defn- pending-row [{:keys [known-order-ids] :as pending} orders]
  (first (filter #(and (= (select-keys pending [:stock-item-id :qty])
                          (select-keys % [:stock-item-id :qty]))
                       (not (contains? known-order-ids (:order-id %))))
                 orders)))

(defn placement-outcome
  "What became of `pending`: `{:placed order-id}`, `{:failed reason}`, or nil while the stock is
   still being checked."
  [pending orders]
  (let [{:keys [order-id status failure-reason]} (pending-row pending orders)]
    (case status
      (nil "pending") nil
      "failed" {:failed failure-reason}
      {:placed order-id})))
