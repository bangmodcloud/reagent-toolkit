# Share one GraphQL answer by its name

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

One place loads, and views far apart read the answer by the name of the query. Use it only when
passing a handle or its data down is impractical. A view that shows what it loads itself uses
`execute`, see [query.md](query.md) and [subscription.md](subscription.md). Also read this file before
you change code that calls `graphql-query`, `graphql-mutate`, `graphql-subscribe` or
`get-data-reaction`. The API `:work` is declared in [spec.md](spec.md).

```clojure
(defn notice-bar
  "Subscribes. Render it once, near the root."
  []
  (r/with-let [_      (graphql-api/graphql-subscribe :work :notice)
               notice (graphql-api/get-data-reaction :work :subscription :notice)]
    [:p {:role "status"} (get-in @notice [:data :notice :text])]))

(defn notice-mark
  "Reads the same answer anywhere on the page. Sends nothing."
  []
  (r/with-let [notice (graphql-api/get-data-reaction :work :subscription :notice)]
    (when (get-in @notice [:data :notice]) [:span "!"])))

(defn shared-project
  "One subscription for each id, however many of these show it."
  [id]
  (r/with-let [opts    {:query-id [:project id]}
               _       (graphql-api/graphql-subscribe opts :work :projectChanged {:id id})
               project (graphql-api/get-data-reaction opts :work :subscription :projectChanged)]
    [:strong (get-in @project [:data :projectChanged :name] "…")]
    (finally (graphql-api/graphql-unsubscribe opts :work :projectChanged))))

(defn load-project!
  "Call it in one place. The readers pass the same :query-id."
  [id]
  (graphql-api/graphql-query {:query-id [:project id]} :work :project {:id id}))

(defn project-name [id]
  (r/with-let [project (graphql-api/get-data-reaction {:query-id [:project id]}
                                                      :work :query :project)]
    [:span (get-in @project [:data :project :name] "…")]))
```

**The answer is the server's own, not the shape of `execute`:** nil, then
`{:data {:notice {…}}}` with the name of the query inside, or `{:errors …}` with or without `:data`.
`:errors` is a list of maps, but can be one map over a websocket, so always give a fallback text:
`(or (:message (first errors)) "Could not load.")`.

## Which answer

| Call | Answer |
| --- | --- |
| Without `opts` | One for each name, shared by everybody, whatever the variables. |
| With `{:query-id id}` **first**, before the API | One for each id. Every call about it takes the same `opts`. |
| `execute` | The handle's own. It neither reads nor changes these. |

## Rules

- Without an id, use this only for data that exists once in the app. **Two callers with different
  variables overwrite each other.** With `graphql-subscribe` in two render bodies they do it without
  end, more than a hundred messages each second.
- **A query's answer is the one that arrived last, not the one asked for last.** So never show a
  record from the answer without an id.
- **`graphql-subscribe` without an id counts no callers.** One `graphql-unsubscribe` ends it for
  everyone, even for a view that has just mounted. So `notice-bar` has no `finally`.
- **With an id it counts them.** Each `graphql-subscribe` needs one `graphql-unsubscribe` with the
  same `opts`, and the last one ends the subscription and removes the answer. So subscribe in a
  `with-let` binding and unsubscribe in its `finally`, never in the render body or a handler.
- **The id holds every variable except `:accessToken`**, as in `{:query-id [:project id filter]}`. A
  caller with the same id and other variables replaces the subscription for all callers.
- **Never let the id be nil.** `{:query-id nil}` is the shared answer. A vector is never nil.
- **The id of a query saves no request.** Each `graphql-query` sends one. Its answer stays until
  `clear-cache!`, also after an unmount, so do not make ids from a search text.
- **`graphql-query` and `graphql-mutate` return a channel that may never deliver**, when the
  connection is lost. Use `raw-execute` for the result of one call.
- **No token is added.** Pass `:accessToken` in the variables. The provider of [auth.md](auth.md)
  still replaces it in a running subscription.
- Key the readers when their `id` can change.
- `get-data-reaction` returns nil for a name that is not declared, so the deref throws.

## Refresh

```clojure
(defn reload-project! [id on-done]
  (let [opts {:query-id [:project id]}]
    (graphql-api/on-next-push! opts :work :projectChanged 5000
      (fn [push] (on-done (some? push))))
    (graphql-api/resubscribe! opts :work :projectChanged)))
```

- Register `on-next-push!` first. `f` gets nil after the timeout, and at once when the answer is
  emptied. `resubscribe!` keeps the answer until the push.
- To refresh a query, call `graphql-query` again. Every reader updates.
- **Do not call `clear-subscription!` with an id that is on the page.** It ends the subscription for
  all callers and forgets their number. A view from before stays empty, and its `finally` can later
  end the subscription of a new view with the same id.

## Sign out

Put `clear-subscription!` for **each** subscription without an id between the two steps of
`sign-out!` in [auth.md](auth.md). Nothing else ends them.

```clojure
(defn sign-out-by-name! [end-session!]
  (end-session!)
  (graphql-api/clear-subscription! :work :notice)
  (graphql-api/clear-cache!))
```

- **Run it before another user signs in.** Otherwise the new pages take over the subscriptions
  without a token, and lose them at the next reconnect.
- An answer of `graphql-query` that is still on its way lands after the last step. Show data about a
  user with `execute`, or load a page.

## Check

- Leave a page with an id: one `stop`. Two views of one id: one `start`.
- Compile and test with the consuming project's own build.
