(ns bangmod.graphql-api.core
  (:require [bangmod.graphql-api.internal :as internal]
            [bangmod.graphql-api.query :as query]
            [bangmod.graphql-api.re-frame :as re-frame-integration]
            [bangmod.graphql-api.slot :as slot]))

(defn make-api
  "Define a GraphQL API and open its websocket, if it has one.

   api-name - keyword identifying this API
   options  - how to reach the server. :http and :ws are re-graph's options:
                :http - {:url \"/graphql\"}. Also :impl, a map of cljs-http request options,
                        such as {:headers {…}}
                :ws   - {:url \"wss://…\"} opens a websocket, which subscriptions need. Queries
                        and mutations use it too, unless :supported-operations #{:subscribe}
                        leaves them to HTTP. :reconnect-timeout is the wait in ms before it
                        connects again (default 5000). Without :ws the API uses HTTP only.
                :ping-interval-seconds - seconds between the pings that keep an idle websocket
                        open (default 60). 0 or less sends none.
   spec     - {:query [...] :mutation [...] :subscription [...]}, each a vector of queries. See
              `bangmod.graphql-api.query` for the form of one. Throws for a mistake in one:
              options below its top, or an argument without a type.

   Example:
     (make-api :shop
       {:http {:url \"/graphql\"}
        :ws   {:url \"wss://example.com/graphql\" :supported-operations #{:subscribe}}}
       {:query        [[:product {:fn-args [:id :ID!]}
                        [:_props :id :name]
                        [:price [:_props :amount :currency]]]]
        :mutation     [[:rename {:fn-args [:id :ID! :name :String!]} [:_props :id :name]]]
        :subscription [[:stock {:fn-args [:id :ID!]} [:_props :id :quantity]]]})"
  [api-name options spec]
  (internal/make-api api-name options spec))

(defn- ensure-declared! [api-name query-type query-name]
  (query/ensure-declared @internal/api-queries api-name query-type query-name))

(defn- slot-of
  "The slot that `opts` names: the one of its :query-id, else the shared one."
  [opts api-name query-name]
  (slot/slot-key api-name query-name (:query-id opts)))

(defn set-auth-provider!
  "Register a 0-arg fn returning the current token and user as {:token … :user-id …}, either of
   which may be nil. nil removes it.

   It is used for subscriptions whose variables have an :accessToken: after a reconnect and after
   `auth-changed!` they are sent again with the provider's :token. It adds no token to a call, so
   pass :accessToken in the variables yourself where the server wants it.

   The :user-id tells whose data a slot holds. A new :accessToken for the same user keeps the
   cached response, and everything else empties it. A reconnect does not send the subscriptions of
   another user again. It empties and forgets their slots, as clear-subscription! does. Without a
   provider a reconnect sends the original variables, and any changed variable empties the slot,
   the token included."
  [f]
  (internal/set-auth-provider! f))

(defn auth-changed!
  "Call this after the token or the user of the auth provider has changed. Every live
   subscription of the current user that still holds another :accessToken is sent again with the
   new one, once, and keeps its cached response meanwhile. Those of another user are left alone.
   Waits for the current call stack, so it may be called between storing the token and the user.
   Does nothing when no token has changed, or without a provider."
  []
  (internal/auth-changed!))

(defn graphql-subscribe
  "Subscribe the slot of `query-name`. Does nothing while `variables` stay the same. Other
   variables replace the subscription and empty the slot, unless only :accessToken changed for
   the user that the auth provider knows. Read the slot with
   (get-data-reaction api-name :subscription query-name). After a dropped connection the
   subscription is sent again by itself. Throws when the api does not declare `query-name`.

   `opts` may come first, as a map. {:query-id id} gives the subscription a slot of its own,
   apart from the one that everybody who names the query shares. `id` is any value, such as
   [:stock 7]. Such a slot counts its callers: every call needs one graphql-unsubscribe with the
   same opts, and the last of those ends the subscription and removes the slot. So call it once
   when a component mounts, in an r/with-let binding, and unsubscribe in its `finally`. A call
   with the variables that the slot already has sends nothing, and one with other variables
   sends the subscription again for all its callers. Read it with
   (get-data-reaction opts api-name :subscription query-name)."
  ([api-name query-name]
   (graphql-subscribe nil api-name query-name {}))
  ([a b c]
   (if (map? a)
     (graphql-subscribe a b c {})
     (graphql-subscribe nil a b c)))
  ([opts api-name query-name variables]
   (ensure-declared! api-name :subscription query-name)
   (if (some? (:query-id opts))
     (internal/retain-subscription! (slot-of opts api-name query-name) variables)
     (internal/graphql-subscribe api-name query-name variables))))

(defn graphql-unsubscribe
  "Cancel a live subscription. The cached response stays.

   With {:query-id id} as `opts` it takes back one graphql-subscribe of that slot. The
   subscription ends with the last one, and the slot is removed with its response."
  ([api-name query-name]
   (internal/graphql-unsubscribe api-name query-name))
  ([opts api-name query-name]
   (if (some? (:query-id opts))
     (internal/release-subscription! (slot-of opts api-name query-name))
     (graphql-unsubscribe api-name query-name))))

(defn resubscribe!
  "Re-open an existing subscription with its last variables so the server pushes a fresh
   snapshot, keeping the cached response in place meanwhile (no loading flash). No-op if the slot
   was never subscribed. `opts` may come first, see graphql-subscribe."
  ([api-name query-name]
   (internal/resubscribe! api-name query-name))
  ([opts api-name query-name]
   (internal/resubscribe-slot! (slot-of opts api-name query-name))))

(defn subscribed-variables
  "The variables the slot was last subscribed with, or nil if it never was (or was cleared or
   cancelled). The cached response is emptied whenever these change, :accessToken aside, so a
   response present in the slot always answers these variables. Use it to tell whose data the
   shared slot holds. `opts` may come first, see graphql-subscribe."
  ([api-name query-name]
   (subscribed-variables nil api-name query-name))
  ([opts api-name query-name]
   (get @internal/a-subscribed-variables (slot-of opts api-name query-name))))

(defn on-next-push!
  "Calls `f` once with the next response the subscription slot receives, even when it equals the
   cached one (a reaction would not fire then), or with nil after `timeout-ms`. Pair with
   `resubscribe!` to read a fresh snapshot. `opts` may come first, see graphql-subscribe."
  ([api-name query-name timeout-ms f]
   (on-next-push! nil api-name query-name timeout-ms f))
  ([opts api-name query-name timeout-ms f]
   (let [k (gensym "next-push")
         [data path] (internal/slot-data (slot-of opts api-name query-name) :subscription)
         before (get-in @data path)
         done (atom false)
         finish! (fn [v]
                   (when (compare-and-set! done false true)
                     (remove-watch data k)
                     (f v)))]
     (add-watch data k (fn [_ _ _ after]
                         (let [v (get-in after path)]
                           (when-not (identical? v before)
                             (finish! v)))))
     (js/setTimeout #(finish! nil) timeout-ms)
     nil)))

(defn clear-subscription!
  "Unsubscribe, drop the cached response, and forget the last variables so the next
   graphql-subscribe for this slot always re-subscribes, even with the same variables. Not for the
   unmount of a component: React renders the next one first, so this would end the subscription
   that it has just started for the same slot.

   With {:query-id id} as `opts` it ends that slot for all its callers at once, whatever their
   number. Their later graphql-unsubscribe does nothing."
  ([api-name query-name]
   (internal/clear-subscription! api-name query-name))
  ([opts api-name query-name]
   (internal/clear-slot! (slot-of opts api-name query-name))))

(defn graphql-query
  "Send a query. Returns a core.async channel that delivers the response,
   {:data …} or {:errors …}, which is also cached in the slot of `query-name`. Throws when the
   api does not declare `query-name`.

   `opts` may come first, as a map. With {:query-id id} the response is cached in the slot of
   that id and not in the one that everybody who names the query shares. The request is sent on
   every call either way."
  ([api-name query-name]
   (graphql-query nil api-name query-name {}))
  ([a b c]
   (if (map? a)
     (graphql-query a b c {})
     (graphql-query nil a b c)))
  ([opts api-name query-name variables]
   (ensure-declared! api-name :query query-name)
   (internal/query-slot! (slot-of opts api-name query-name) variables)))

(defn graphql-mutate
  "Send a mutation. Returns a channel, caches the response, takes `opts` and throws like
   `graphql-query`."
  ([api-name query-name]
   (graphql-mutate nil api-name query-name {}))
  ([a b c]
   (if (map? a)
     (graphql-mutate a b c {})
     (graphql-mutate nil a b c)))
  ([opts api-name query-name variables]
   (ensure-declared! api-name :mutation query-name)
   (internal/mutate-slot! (slot-of opts api-name query-name) variables)))

(defn start-ping
  "Starts (or restarts) the keep-alive ping loop for an api, at the :ping-interval-seconds given
   to `make-api`, which already does this for every websocket api. Does nothing when that is 0 or
   less."
  [api-name]
  (internal/start-ping! api-name))

(defn stop-ping
  [api-name]
  (internal/stop-ping! api-name))

(defn ping-now
  "Sends a single ping immediately, outside the interval."
  [api-name]
  (internal/ping-now! api-name))

(defn ws-ready-reaction
  "Reactive true/false/nil for whether `api-name`'s websocket is connected and ready. nil means
   there is no such websocket."
  [api-name]
  (internal/ws-ready-reaction api-name))

(defn reconnect!
  "Opens api-name's websocket right now instead of waiting for re-graph's own :reconnect-timeout
   loop. Pair with disabled-auto-reconnect-timeout-ms in make-api's :ws options so callers can
   drive their own retry/backoff policy."
  [api-name]
  (internal/reconnect! api-name))

(defn online-reaction
  "Reactive browser network state: false right after the OS reports offline, before any websocket
   notices."
  []
  (internal/watch-network!)
  internal/a-online)

(defn last-close-reaction
  "Reactive {:code int :reason string} for api-name's most recent websocket close event, or nil
   before its first close."
  [api-name]
  (internal/last-close-reaction api-name))

(def disabled-auto-reconnect-timeout-ms
  "A :reconnect-timeout large enough that re-graph's own built-in reconnect loop never
   meaningfully fires on its own. Use this in make-api's :ws options for any api whose
   retry/backoff policy is driven by app code (via reconnect!) instead of re-graph's fixed
   interval."
  (* 24 60 60 1000))

(defn init
  "Initialize the GraphQL API module. Sets up re-frame integration to sync the cached responses
   into re-frame db at [:_graphql-api :data], and those of slots with a :query-id at
   [:_graphql-api :by-id api-name query-type query-name id]."
  []
  (re-frame-integration/integrate {:data-atom    internal/a-data
                                   :id-data-atom internal/a-id-data}))

(defn get-data-reaction
  "A reaction of the latest response in a slot, nil when there is none. `query-type` is :query,
   :mutation or :subscription. Sends nothing. With {:query-id id} as `opts` first, it is the slot
   of that id."
  ([api-name query-type query-name]
   (get-in @internal/a-reactions [api-name query-type query-name]))
  ([opts api-name query-type query-name]
   (if-some [id (:query-id opts)]
     (internal/id-reaction api-name query-type query-name id)
     (get-data-reaction api-name query-type query-name))))

(defn clear-cache!
  "Reset all cached query/mutation/subscription data, of the slots with a :query-id too. Call on
   logout so a subsequent session on the same browser never sees the previous user's cached
   GraphQL responses, and forget whose data the subscriptions held."
  []
  (internal/clear-cache!))
