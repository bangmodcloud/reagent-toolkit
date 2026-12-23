(ns shop.web.component.live
  "What a screen shows around a stream's view: before the first frame, and while it is cut off."
  (:require [shop.web.common.stream :as stream]))

(defn loading []
  [:div.shop-loading {:role "status"}
   [:span.spinner-border {:aria-hidden true}]
   [:span "Loading…"]])

(defn connection
  "A line saying the view may be out of date, while `handle`'s stream is being opened again."
  [handle]
  (when (stream/last-error handle)
    [:p.shop-reconnecting {:role "status"} "Connection lost. Reconnecting…"]))
