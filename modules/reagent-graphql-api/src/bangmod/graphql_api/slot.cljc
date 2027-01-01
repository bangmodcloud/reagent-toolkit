(ns bangmod.graphql-api.slot
  "Whose data a subscription slot holds. Pure, so the rule is unit-tested under `:node-test`.

   Every subscription has one slot, shared by all components. A response that stays there while
   another record or another user is asked for would be read as the answer to that.

   A slot is the vector [api-name query-name], or [api-name query-name id] for a caller that
   passes :query-id and so has a slot of its own. What `execute` returns is the id of its slot.

   `auth` is what the auth provider returned, `{:token :user-id}`, or nil when the app has not
   registered one.")

(defn owner
  "Who a response to `variables` belongs to. A new token alone does not change that. Without a
   provider a new token may just as well be another user's, so there it counts."
  [auth variables]
  (if auth
    {:user-id (:user-id auth) :variables (dissoc variables :accessToken)}
    {:variables variables}))

(defn keep-response?
  "Whether the cached `response` of a slot owned by `previous` still answers a new subscription
   of `owner`. It never does for a user that the provider does not know, nor after an error."
  [previous owner response]
  (and (= previous owner)
       (or (some? (:user-id owner)) (not (contains? owner :user-id)))
       (some? (:data response))
       (nil? (:errors response))))

(defn with-current-token
  "`variables` as they are sent again after a reconnect. The token in them may have expired
   since, so the provider's replaces it."
  [auth variables]
  (if (and auth (contains? variables :accessToken))
    (assoc variables :accessToken (:token auth))
    variables))

(defn send-again?
  "Whether a subscription that `user-id` made may be sent again after a reconnect, where the user
   may have changed since. For a user that the provider did not know, only a token that is gone
   tells that they have signed out."
  [user-id auth variables]
  (cond
    (nil? auth)     true
    (some? user-id) (= user-id (:user-id auth))
    :else           (or (nil? (:accessToken variables)) (some? (:token auth)))))

(defn slot-key
  "The slot of a query: the one that everybody who names it shares, or the one of `id`."
  [api-name query-name id]
  (if (some? id)
    [api-name query-name id]
    [api-name query-name]))

(defn retain
  "`counts`, slot -> number of callers, with one more caller of `slot`."
  [counts slot]
  (update counts slot (fnil inc 0)))

(defn release
  "`counts` with one caller of `slot` less. The entry goes with the last one, which tells that
   the subscription can end. A slot that nobody holds stays as it is."
  [counts slot]
  (let [left (dec (get counts slot 0))]
    (if (pos? left)
      (assoc counts slot left)
      (dissoc counts slot))))

(defn dissoc-in
  "`m` without the value at `path`, and without the maps that this leaves empty."
  [m [k & ks]]
  (if ks
    (let [child (dissoc-in (get m k) ks)]
      (if (seq child)
        (assoc m k child)
        (dissoc m k)))
    (dissoc m k)))
