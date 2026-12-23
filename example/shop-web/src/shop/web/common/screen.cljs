(ns shop.web.common.screen
  "What a screen remembers about itself (an open dialog, a chosen tab), as one block in app-db.
   Nothing the server said and nothing typed into a form belongs in it."
  (:require [re-frame.core :as rf]))

(defn- ->path [k]
  (if (vector? k) k [k]))

(defn register!
  "Registers, for `screen` (a namespaced keyword), its block at `path`: the subscription
   `[screen]`, or `[screen k]` for a key or a path in it; the event `[<screen>-set k v]`; and
   `[<screen>-reset]`, which the view dispatches when it unmounts. An unwritten block reads as
   `initial`."
  [screen path initial]
  (let [event-id #(keyword (namespace screen) (str (name screen) %))
        block #(get-in % path initial)]
    (rf/reg-event-db (event-id "-reset")
      (fn [db _] (assoc-in db path initial)))
    (rf/reg-event-db (event-id "-set")
      (fn [db [_ k v]] (assoc-in db path (assoc-in (block db) (->path k) v))))
    (rf/reg-sub screen
      (fn [db [_ k]]
        (if (some? k)
          (get-in (block db) (->path k))
          (block db))))))
