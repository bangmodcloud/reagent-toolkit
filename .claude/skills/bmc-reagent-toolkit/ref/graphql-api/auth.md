# Tokens, a change of user and sign-out with GraphQL

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

Send a token with subscriptions, queries and mutations, replace it while pages stay open, and leave
nothing of a user behind after sign-out. The declaration of `:work` below stands in for the one in
[spec.md](spec.md).

```clojure
;; {:token "…" :user-id "…"} while somebody is signed in, else nil
(defonce session (r/atom nil))

(graphql-api/defapi :work
  {:http {:url  "/graphql"
          :impl (fn []
                  (when-let [token (:token @session)]
                    {:headers {"Authorization" (str "Bearer " token)}}))}
   :ws   {:url (str "wss://" js/window.location.host "/graphql")
          :supported-operations #{:subscribe}}}
  {:query        [[:projects [:_props :id :name]]]
   :subscription [[:inbox {:fn-args [:accessToken :String!]}
                   [:_props :id :text]]]})

(defn init-auth!
  "Call once at startup, before the first render."
  []
  (graphql-api/set-auth-provider! (fn [] @session)))

(defn session-changed!
  "After a login and after every token refresh."
  [token user-id]
  (reset! session {:token token :user-id user-id})
  (graphql-api/auth-changed!))

(defn inbox []
  (r/with-let [messages (graphql-api/execute :work :inbox)]
    (let [{:keys [data error message-count]} @messages]
      (cond
        (pos? message-count) [:ul (for [{:keys [id text]} data]
                                    ^{:key id} [:li text])]
        error                [:p {:role "alert"} (:message error)]
        :else                [:p "Loading…"]))
    (finally (graphql-api/unsubscribe! messages))))

(defn sign-out! []
  (reset! session nil)
  (graphql-api/clear-cache!))

(defn app [login-page]
  (if-let [{:keys [user-id]} @session]
    ^{:key user-id} [:main [inbox]]
    [login-page]))
```

| Call | Contract |
| --- | --- |
| `(graphql-api/set-auth-provider! f)` | `f` takes no arguments and returns `{:token … :user-id …}`. Both may be nil, and so may the whole map. nil removes it. |
| `(graphql-api/auth-changed!)` | Call it after the token or the user changed. It sends every running subscription of the same user that has another `:accessToken` again, once. |
| `:impl` as a function | Called for every HTTP request, so the header holds the token of that moment. |

## What happens to a running subscription

| Event | With a provider | Without one |
| --- | --- | --- |
| `auth-changed!` after a new token, same user | Goes out again with the new token, once. `:data` stays | Nothing. It keeps the token of its start |
| Reconnect, same user | Goes out with the current token, `:data` stays | Goes out with the `:params` it had |
| Reconnect while the provider names no user, as before a sign-in | Goes out, but `:data` is emptied first | – |
| Reconnect after a change of user or a sign-out | **Nothing goes out.** `:data` is nil and `:error` says that it has ended | Goes out with the `:params` it had |

## Rules

- **Name the argument `:accessToken` in the spec, and leave it out of `:params`.** `execute`,
  `raw-execute` and `subscribe` fill it in from the provider on each call. One in `:params` wins, and
  it is the old one when the handle is executed again. No other name is filled in.
- **Call `auth-changed!` after every token refresh.** Otherwise a view that stays mounted keeps its
  first token until the next reconnect. Without a provider it does nothing.
- **Return a `:user-id` from the provider.** Without it `auth-changed!` sends nothing.
- `auth-changed!` waits for the current call stack, so it may run between storing the token and
  storing the user.
- **Header names are strings.** With a keyword the request is never sent.
- The websocket carries no `Authorization` header. The server gets the token from the variables,
  or from `:connection-init-payload` in `:ws`, which is read once and cannot change.
- A refused HTTP request has `{:status 401}` in its `:error`. The library neither refreshes nor
  retries. There is no handler for it: test `(= 401 (:status error))` in the caller.
- `graphql-query`, `graphql-mutate` and `graphql-subscribe` add no token. See
  [by-name.md](by-name.md).

## Sign out

- **The safest sign-out loads a page:** `(js/window.location.assign "/login")` after the server has
  ended the session. It closes the websocket and removes every answer. Prefer it when the server
  knows the user from a cookie or from `:connection-init-payload`: `sign-out!` leaves the
  connection open, and it keeps the user it was opened with.
- To stay on the page, keep the order of `sign-out!`. First the session: the signed-in pages
  unmount, and every `finally` ends its subscription. Then `clear-cache!`, which empties the handles
  that are still on the page and drops the answers that are still on their way.
- **A view without its `finally` goes on receiving the user's data after `sign-out!`.** A handle that
  no component owns needs its own `unsubscribe!`.
- The root must render nothing of the signed-in pages while the session is nil, and must have the
  user in its `:key`, as `app` does.
- **If anything uses `graphql-subscribe` without a `:query-id`, `sign-out!` needs one more step**, see
  [by-name.md](by-name.md).

## With the session code of this skill

[../app/session.md](../app/session.md) keeps the token in `token` and a new `:id` for every sign-in
in `session`. Use those two, and call this at startup instead of `init-auth!`. `end-session!` is step
one there.

```clojure
(defn init-graphql-auth! []
  (graphql-api/set-auth-provider! (fn [] {:token @token :user-id (:id @session)}))
  (add-watch token ::graphql (fn [_ _ _ _] (graphql-api/auth-changed!))))
```

## Check

- Refresh the token: one `start` for each subscription with a token, and the page does not flash.
- Sign out: one `stop` for each subscription. Sign in as another user, with the websocket cut in
  between: nothing of the first user is sent or shown.
