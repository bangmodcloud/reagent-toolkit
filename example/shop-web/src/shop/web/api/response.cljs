(ns shop.web.api.response
  "Reads shop-api's envelope out of a request's `{:success? … :data …}`. What the session calls in
   `api.bff` answer with on success is outside the envelope and is not read here.")

(defn- body [res]
  (if (:success? res)
    (:data res)
    (get-in res [:data :response])))

(defn payload
  "What the server answered with; nil on a failure."
  [res]
  (when (:success? res)
    (:data (body res))))

(defn reason
  "The word for the rule that refused a command, the same word a failed order carries on its row.
   nil when no rule was involved."
  [res]
  (:reason (body res)))

(defn error-message
  "The server's own sentence for a failure; nil on success, when no server answered, or when the
   token was stale and no new one could be had."
  [res]
  (when-not (= "token-stale" (reason res))
    (:error (body res))))

(defn unauthorized?
  "Did the server answer, and refuse for want of a session?"
  [res]
  (and (not (:success? res))
       (= 401 (get-in res [:data :status]))))
