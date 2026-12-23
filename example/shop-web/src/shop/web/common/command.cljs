(ns shop.web.common.command
  "From a form's submission to a request and back to its outcome. What the command changed arrives
   over the stream of the screen that shows it."
  (:require [bangmod.http-api.core :as http-api]
            [clojure.core.async :as a]
            [shop.web.api.response :as response]))

(defn request-ch
  "Sends the request → a channel with its one `{:success? … :data …}`."
  ([api endpoint] (request-ch api endpoint {}))
  ([api endpoint opts] (http-api/raw-execute api endpoint opts)))

(defn request
  "`request-ch` as a promise, which is what a submission can hand to `dispatch`."
  ([api endpoint] (request api endpoint {}))
  ([api endpoint opts]
   (js/Promise. (fn [resolve]
                  (a/take! (request-ch api endpoint opts) resolve)))))

(defn outcome
  "A result as a submission's outcome: nil for success, else a sentence for the form. `reason->text`
   has the screen's own words for the rules that may refuse; the server's are used for the rest."
  ([res] (outcome res {}))
  ([res reason->text]
   (when-not (:success? res)
     (or (get reason->text (response/reason res))
         (response/error-message res)
         "The shop did not answer. Try again in a moment."))))

(defn submit
  "`request`, then its `outcome`."
  ([api endpoint opts] (submit api endpoint opts {}))
  ([api endpoint opts reason->text]
   (.then (request api endpoint opts) #(outcome % reason->text))))
