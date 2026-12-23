(ns shop.web.feature.admin.logic)

(def reason->text
  "The sentence for each rule that can refuse a command on a shipment."
  {"shipment-already-dispatched" "This shipment is already on its way."
   "shipment-not-dispatched" "This shipment has not left yet."})

(defn next-step
  "What an admin can do for the order's shipment now: `:ship`, `:deliver`, or nil."
  [{:keys [shipment]}]
  (case (:status shipment)
    "pending" :ship
    "dispatched" :deliver
    nil))
