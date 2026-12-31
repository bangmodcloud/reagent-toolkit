# Tokens, a change of user and sign-out with GraphQL

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

Send a token with subscriptions, queries and mutations, replace it while pages stay open, and leave
nothing of a user behind after sign-out. The API is made by `init-api!` below, not by the one in
[spec.md](spec.md).

```clojure
;; {:token "…" :user-id "…"} while somebody is signed in, else nil
(defonce session (r/atom nil))

(defn init-api! []
  (graphql-api/set-auth-provider! (fn [] @session))
  (graphql-api/make-api :work
    {:http {:url  "/graphql"
            :impl (fn []
                    (when-let [token (:token @session)]
                      {:headers {"Authorization" (str "Bearer " token)}}))}
     :ws   {:url (str "wss://" js/window.location.host "/graphql")
            :supported-operations #{:subscribe}}}
    {:query        [[:projects [:_props :id :name]]]
     :subscription [[:inbox {:fn-args [:accessToken :String!]}
                     [:_props :id :text]]
                    [:notice [:_props :id :text]]]}))

(defn session-changed!
  "After a login and after every token refresh."
  [token user-id]
  (reset! session {:token token :user-id user-id})
  (graphql-api/auth-changed!))

(defn inbox []
  (r/with-let [opts     {:query-id [:inbox]}
               _        (graphql-api/graphql-subscribe opts :work :inbox
                                                       {:accessToken (:token @session)})
               messages (graphql-api/get-data-reaction opts :work :subscription :inbox)]
    (let [{:keys [data errors] :as push} @messages]
      (cond
        (nil? push) [:p "Loading…"]
        errors      [:p {:role "alert"} (or (:message (first errors)) "Could not load.")]
        :else       [:ul (for [{:keys [id text]} (:inbox data)]
                           ^{:key id} [:li text])]))
    (finally (graphql-api/graphql-unsubscribe opts :work :inbox))))

(defn notice-bar
  "A shared subscription: no opts, no finally."
  []
  (r/with-let [_      (graphql-api/graphql-subscribe :work :notice)
               notice (graphql-api/get-data-reaction :work :subscription :notice)]
    [:p {:role "status"} (get-in @notice [:data :notice :text])]))

(defn sign-out! []
  (reset! session nil)
  (graphql-api/clear-subscription! :work :notice)
  (graphql-api/clear-cache!))

(defn app [login-page]
  (if-let [{:keys [user-id]} @session]
    ^{:key user-id} [:main [notice-bar] [inbox]]
    [login-page]))
```

| Call | Contract |
| --- | --- |
| `(graphql-api/set-auth-provider! f)` | `f` takes no arguments and returns `{:token … :user-id …}`. Both may be nil, and so may the whole map. Set it before `make-api`. nil removes it. |
| `(graphql-api/auth-changed!)` | Call it after the token or the user changed. It sends every running subscription of the same user again that has another `:accessToken`, once. |
| `:impl` as a function | Called for every HTTP request, so the header holds the token of that moment. |

## What happens to a running subscription

| Event | With a provider | Without one |
| --- | --- | --- |
| `auth-changed!` after a new token, same user | Goes out again with the new token, once. The answer stays | Nothing. It keeps the token of its start |
| Reconnect, same user | Goes out with the current token, the answer stays | Goes out with the variables it had |
| Reconnect after a change of user or a sign-out | **Nothing goes out.** The slot is emptied and forgotten | Goes out with the variables it had |
| A caller of the same id brings a new token | Joins it, the answer stays | Starts again for all callers, the slot is emptied |

## Rules

- **`:accessToken` is read once, at mount.** Only `auth-changed!` brings a new token to a view that
  stays mounted, so call it after every refresh. It needs the provider.
- **The variable must be named `:accessToken`.** `auth-changed!` does not see any other name.
- **Leave the token out of `:query-id`.** With it, a view that mounts after a refresh gets a second
  subscription beside the first.
- **The provider adds no token to a call.** Put `:accessToken` into the variables of every query,
  mutation and subscription whose spec has it, and use `:impl` for a header.
- **Return a `:user-id` from the provider.** Without it `auth-changed!` sends nothing.
- `auth-changed!` waits for the current call stack, so it may run between storing the token and
  storing the user.
- **Header names are strings.** With a keyword the request is never sent.
- The websocket carries no `Authorization` header. The server gets the token from the variables,
  or from `:connection-init-payload` in `:ws`, which is read once at `make-api` and cannot change.
- A refused HTTP request is `{:errors [{:message "…" :extensions {:status 401}}]}`. The library
  neither refreshes nor retries. Test `(= 401 (-> errors first :extensions :status))` in the caller.

## Sign out

- **The safest sign-out loads a page:** `(js/window.location.assign "/login")` after the server has
  ended the session. It closes the websocket and removes every answer. Prefer it when the server
  knows the user from a cookie or from `:connection-init-payload`: `sign-out!` leaves the
  connection open, and it keeps the user it was opened with.
- To stay on the page, keep the order of `sign-out!`. First the session: the signed-in pages
  unmount, and every `finally` ends its subscription. Then `clear-subscription!` for **each** shared
  subscription. Last `clear-cache!`, for the answers of queries and mutations.
- **A view without its `finally` goes on receiving the user's data after `sign-out!`.**
- The root must render nothing of the signed-in pages while the session is nil, as `app` does.
- **Run `sign-out!` before another user signs in**, never `session-changed!` from one user to the
  next. The new pages would take over the subscriptions without a token, and lose them at the next
  reconnect.
- **An answer still on its way lands in its slot after `sign-out!`**, with or without an id. Read
  queries about a user from the channel, as in [query.md](query.md), or load a page.

## With the session code of this skill

[../app/session.md](../app/session.md) keeps the token in `token` and a new `:id` for every sign-in
in `session`. Use those two, and call this before `make-api`. `end-session!` is step one there.

```clojure
(defn init-graphql-auth! []
  (graphql-api/set-auth-provider! (fn [] {:token @token :user-id (:id @session)}))
  (add-watch token ::graphql (fn [_ _ _ _] (graphql-api/auth-changed!))))
```

## Check

- Refresh the token: one `start` for each subscription with a token, and the page does not flash.
- Sign out: one `stop` for each subscription. Sign in as another user, with the websocket cut in
  between: nothing of the first user is sent or shown.
