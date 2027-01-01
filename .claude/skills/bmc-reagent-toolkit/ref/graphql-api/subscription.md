# Show live data from a GraphQL subscription

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

A view that follows one record live, two records side by side, other parameters in a mounted view,
and live data that no component owns. The API `:work` is declared in [spec.md](spec.md) and has
`:ws`.

```clojure
(defn live-project [id]
  (r/with-let [project (graphql-api/execute :work :projectChanged {:params {:id id}})]
    (let [{:keys [data error connected? message-count]} @project]
      (cond
        (pos? message-count) [:div
                              [:h1 (:name data)]
                              (when-not connected? [:p {:role "status"} "Reconnecting…"])
                              (when error [:p {:role "alert"} (:message error)])]
        error                [:p {:role "alert"} (:message error)]
        :else                [:p "Loading…"]))
    (finally (graphql-api/unsubscribe! project))))

(defn live-project-page [id]
  ^{:key id} [live-project id])

(defn compare-page [id other-id]
  [:<> [live-project-page id] [live-project-page other-id]])
```

The handle derefs to a map from the start, unlike that of a query:

| Key | Value |
| --- | --- |
| `:message-count` | How many pushes brought data, equal ones included. 0 until the first one. A reconnect does not reset it. |
| `:data` | The latest push, without the name of the subscription around it. |
| `:error` | nil, or a map with `:message` and `:errors` for the latest push. `:data` keeps the last good one. The next good push removes it. |
| `:connected?` | Whether the websocket works and the subscription runs. |

## Rules

- **Call `execute` in an `r/with-let` binding and `unsubscribe!` in its `finally`.** Without the
  `finally` the server goes on sending after the page is gone. In the render body every render would
  start one more subscription.
- **Loading is `message-count` 0 without an `error`.** `(nil? @project)` is never true here, and
  `:data` can be nil in a push.
- **Key the component when its `id` can change**, as `live-project-page` does. The bindings do not
  run again, so without the key it stays on the first record.
- **Each call has its own subscription.** `unsubscribe!` ends that one and never another, also when
  another page shows the same record, and after a reconnect, `clear-subscription!` or a change of
  user. A second `unsubscribe!` does nothing. Afterwards `execute` with the handle does nothing
  either.
- **The API needs `:ws`.** Without it `execute` throws
  `projectChanged in API: work is a subscription, and the API has no websocket.`
- **Each push replaces `:data`**, so the server must push the complete state, and must push it when
  a subscription starts. If it only pushes changes, load the state with [a query](query.md) and
  execute that handle again on each push, from `:on-message`.
- **Write no code for a lost connection.** The library subscribes again by itself, once, and `:data`
  stays on the page meanwhile. It is not an `:error`. See [connection.md](connection.md).
- For the rows of a list, use one subscription that returns the whole list, not one for each row.
- When several views show the same record, let one of their parents call `execute` and pass the
  handle down. For views far apart see [by-name.md](by-name.md).
- Render from the handle. `:on-message` and `:on-error` are for something besides the view, such as
  a sound. Never copy pushes into another atom or into app-db.
- `raw-execute` throws for a subscription.
- A component that suspends or throws before it has mounted may never run its `finally`. Put a
  boundary around its children, not around the component itself.

## Other parameters, or a fresh snapshot

```clojure
(defn project-switcher [ids]
  (r/with-let [project (graphql-api/execute :work :projectChanged {:params {:id (first ids)}})]
    [:div
     (for [id ids]
       ^{:key id}
       [:button {:type "button" :on-click #(graphql-api/execute project {:params {:id id}})} id])
     [:button {:type "button" :on-click #(graphql-api/execute project)} "Refresh"]
     [:h1 (:name (:data @project) "Loading…")]]
    (finally (graphql-api/unsubscribe! project))))
```

- With other `:params` the handle starts empty and the old subscription ends.
- With the same ones the server is asked for a new first push, and `:data` stays until it is there.

## Live data that no component owns

```clojure
(defonce watched (atom nil))

(defn stop-watching! []
  (graphql-api/unsubscribe! @watched)
  (reset! watched nil))

(defn watch-project! [id on-change]
  (stop-watching!)
  (reset! watched
          (graphql-api/subscribe :work :projectChanged
                                 {:params {:id id} :on-message on-change})))
```

- `subscribe` is `execute` for subscriptions only. Keep the handle, or nothing can end it.
- Call `stop-watching!` on sign-out. No `finally` does it.

## Check

- Change the ID: "Loading…" appears, then the new record, with one `start` and one `stop` in the
  network tab. Leave the page: one `stop`. With the page idle, no `start` goes out.
- Compile and test with the consuming project's own build.
