(ns bangmod.graphql-api.call
  "What one `execute` call shows, and how the server's answers get there, with the transport and
   the atoms passed in. Kept free of reagent and re-graph, so it is unit-tested under
   `:node-test`."
  (:require [clojure.core.async :as a]
            [clojure.string :as str]))

;; ===== answers =====

(defn- error-of
  "The `:error` for the `errors` of an answer. They are a list of maps, but one map for an error
   outside the answer, which only a websocket delivers."
  [errors]
  (let [errors (cond
                 (map? errors)        [errors]
                 (sequential? errors) (vec errors)
                 :else                [{:message (str errors)}])
        text   #(when (and (string? %) (not (str/blank? %))) %)
        status (some #(get-in % [:extensions :status]) errors)]
    (cond-> {:message (or (some (comp text :message) errors) "The server answered with an error.")
             :errors  errors}
      (some? status) (assoc :status status))))

(defn result
  "What the `response` to `query-name` is for its caller, in the shape of `bangmod.http-api`:
   {:success? true :data …} or {:success? false :error {:message … :errors […]}}. `:data` is the
   value of the query, without the map that names it. A failure has it too where the server
   answered in part."
  [query-name response]
  (let [errors (:errors response)
        data   (get-in response [:data (keyword (name query-name))])]
    (cond
      (if (coll? errors) (seq errors) (some? errors))
      (cond-> {:success? false :error (error-of errors)}
        (some? data) (assoc :data data))

      (and (map? response) (contains? response :data))
      {:success? true :data data}

      ;; An empty body, or the text of an answer with another content type.
      :else
      {:success? false
       :error    {:message "The server did not send a GraphQL answer." :errors [] :response response}})))

(defn data?
  "Whether a `result` brought data, which a partial failure does as well. nil is data too, when the
   server says that there is no such record."
  [{:keys [success? data]}]
  (or success? (some? data)))

;; ===== queries and mutations =====

(def default-timeout-ms 10000)

(def timed-out
  {:success? false
   :error    {:message "The server did not answer in time." :errors [] :status -1}})

(defn ask!
  "Sends one request with `fire!`, a function that takes a callback for the response. Returns a
   channel that always delivers one `result`: that of the response, or a failure after
   `timeout-ms`. A response lost with its websocket would never arrive. `give-up!` runs in that
   case, and a response that comes later is ignored."
  [{:keys [query-name timeout-ms fire! give-up!]}]
  (let [answered (a/promise-chan)]
    (fire! (fn [response] (a/put! answered (result query-name response))))
    (a/go
      (let [[answer port] (a/alts! [answered (a/timeout (or timeout-ms default-timeout-ms))]
                                   :priority true)]
        (if (= port answered)
          answer
          (do (give-up!)
              timed-out))))))

(defn after-request
  "What a query shows after the `result` of its latest request. A failure keeps the last data
   beside it, if that belongs to the same `owner` (see `bangmod.graphql-api.slot/owner`). Another
   record's data would be read as an answer to this request."
  [shown owner result]
  (with-meta
    (cond-> result
      (and (not (data? result))
           (contains? shown :data)
           (= owner (::owner (meta shown))))
      (assoc :data (:data shown)))
    {::owner owner}))

;; ===== subscriptions =====

(def waiting
  "What a subscription shows before its first push, beside `:connected?`."
  {:data nil :message-count 0 :error nil})

(def user-changed
  {:message "This subscription has ended, because its user has signed out or changed." :errors []})

(defn after-push
  "What a subscription shows after the `result` of one more push. `:message-count` counts those with
   data, so that two equal ones can be told apart, and a nil from nothing at all. An error leaves
   the last data in place."
  [shown {:keys [data error] :as result}]
  (cond-> (assoc (or shown waiting) :error error)
    (data? result) (-> (assoc :data data)
                       (update :message-count inc))))

;; ===== storage =====
;; A call stores what it shows together with `cleared`, the number of times that `clear-cache!` had
;; run by then. So clear-cache! empties all calls by counting one up, and needs no list of them,
;; which would keep every query that was ever sent.

(defn visible
  "What a call shows of what it has `stored`, nil if `clear-cache!` has run since."
  [stored cleared]
  (when (= cleared (:cleared stored))
    (:value stored)))

(defn store
  "`stored` with `f` applied to what the call shows."
  [stored cleared f]
  {:cleared cleared :value (f (visible stored cleared))})

(defn request!
  "Shows the result that `channel` delivers for the latest request of a call. Drops it when the call
   has asked again since, whichever answer comes first. It is stored with the count of when it was
   asked for, so it does not show either when `clear-cache!` has run since: it may be the answer
   for a user who has signed out."
  [{:keys [a-stored a-latest a-cleared]} owner channel]
  (let [n       (swap! a-latest inc)
        cleared @a-cleared]
    (a/take! channel
             (fn [result]
               (when (= n @a-latest)
                 (swap! a-stored store cleared #(after-request % owner result)))))
    nil))
