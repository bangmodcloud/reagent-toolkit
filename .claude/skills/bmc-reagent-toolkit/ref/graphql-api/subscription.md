# Show live data from a GraphQL subscription

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

A view that follows one record live, two records side by side, a reader elsewhere on the page, one
subscription for the whole app, and a fresh snapshot. The API `:work` is declared in
[spec.md](spec.md) and has `:ws`.

```clojure
(defn live-project [id]
  (r/with-let [opts    {:query-id [:project id]}
               _       (graphql-api/graphql-subscribe opts :work :projectChanged {:id id})
               project (graphql-api/get-data-reaction opts :work :subscription :projectChanged)]
    (let [{:keys [data errors] :as push} @project]
      (cond
        (nil? push) [:p "Loading…"]
        errors      [:p {:role "alert"} (or (:message (first errors)) "Could not load.")]
        :else       [:h1 (get-in data [:projectChanged :name])]))
    (finally (graphql-api/graphql-unsubscribe opts :work :projectChanged))))

(defn live-project-page [id]
  ^{:key id} [live-project id])

(defn compare-page [id other-id]
  [:<> [live-project-page id] [live-project-page other-id]])

(defn project-title
  "Reads what live-project subscribes to. Subscribes to nothing itself."
  [id]
  (r/with-let [project (graphql-api/get-data-reaction {:query-id [:project id]}
                                                      :work :subscription :projectChanged)]
    [:strong (get-in @project [:data :projectChanged :name] "No project")]))
```

| Value of the reaction | When |
| --- | --- |
| `nil` | Nothing was pushed yet for these variables, or nobody subscribes. |
| `{:data {:projectChanged {…}}}` | The latest push. It replaces the one before. |
| `{:errors …}` | The server refused the subscription, or a push failed. |

## Rules

- **Subscribe in an `r/with-let` binding, unsubscribe in its `finally`, and pass the same `opts` to
  every call.** `opts` is a map and comes first, before the API.
- **Each call counts.** `graphql-subscribe` with an id adds a caller, `graphql-unsubscribe` removes
  one, and the last one ends the subscription and removes the slot. So never call it in the render
  body or in a handler: the count then never returns to 0, and the subscription never ends.
- `finally` is safe with an id. React mounts the next view before it unmounts the old one, so for
  the same id the count goes from 1 to 2 and back to 1, and the subscription goes on.
- **Key the component when its `id` can change**, as `live-project-page` does. The bindings do not
  run again, so without the key it stays on the first record.
- **The id holds every variable except `:accessToken`.** With a filter write
  `{:query-id [:project id filter]}`. A caller with the same id and other variables replaces the
  subscription for all callers. All of them show its data, also after it has unmounted.
- **Never let the id be nil.** `{:query-id nil}` and `{}` mean the shared slot below. A vector such
  as `[:project id]` is never nil, even before `id` is known.
- Components with the same id and equal variables share one subscription, and one `start` goes out.
- **The API needs `:ws`.** Without it `graphql-subscribe` raises no error, and the slot stays nil.
- A name that is not declared throws `Subscription not found: … in API: work` at the call.
- `(nil? push)` is loading. Test `errors` before `data`.
- **Each push replaces the slot**, so the server must push the complete state, and must push it when
  a subscription starts. If it only pushes changes, load the state with
  [a query](query.md) and ask again on each push.
- After a lost connection the library subscribes again by itself, once, and the last push stays on
  the page meanwhile. Write no code for that. See [connection.md](connection.md).
- For the rows of a list, use one subscription that returns the whole list, not one for each row.
- Never copy pushes into another atom or into app-db. To read them from app-db, call
  `(graphql-api/init)` once at startup. The push is then at
  `[:_graphql-api :by-id :work :subscription :projectChanged [:project id]]`.

## One subscription for the whole app

Without `opts`, everybody who names the subscription shares one slot. Use this only for data that
exists once: one component near the root subscribes, and any other reads it by name.

```clojure
(defn notice-bar []
  (r/with-let [_      (graphql-api/graphql-subscribe :work :notice)
               notice (graphql-api/get-data-reaction :work :subscription :notice)]
    [:p {:role "status"} (get-in @notice [:data :notice :text])]))
```

- **These callers are not counted.** One `graphql-unsubscribe` ends it for everyone, even for a view
  that has just mounted, so `notice-bar` has no `finally`. End it on sign-out, see
  [auth.md](auth.md).
- **Never let two components subscribe to one name with different variables.** If both do it in the
  render body and read the slot, they replace each other's subscription without end, more than a
  hundred messages each second. Give each a `:query-id`.
- It is mirrored to `[:_graphql-api :data :work :subscription :notice]`.

## Ask for a fresh snapshot

```clojure
(defn reload-project! [id on-done]
  (let [opts {:query-id [:project id]}]
    (graphql-api/on-next-push! opts :work :projectChanged 5000
      (fn [push] (on-done (some? push))))
    (graphql-api/resubscribe! opts :work :projectChanged)))
```

- Register `on-next-push!` first, then call `resubscribe!`, which keeps the slot until the push.
- `f` gets nil after the timeout, and also at once when the slot is emptied. nil means "no push".
- **Do not call `clear-subscription!` with an id that is on the page.** It ends the subscription for
  all callers and forgets the count. A view from before stays on "Loading…", and its `finally` can
  later end the subscription of a new view with the same id.
- **`clear-cache!` is for a logout.** A mounted view stays on "Loading…" after it, whatever the
  server pushes, until `resubscribe!` with the same `opts` or a reconnect.

## Check

- Change the ID: "Loading…" appears, then the new record, with one `start` and one `stop` in the
  network tab. Leave the page: one `stop`. With the page idle, no `start` goes out.
- Compile and test with the consuming project's own build.
