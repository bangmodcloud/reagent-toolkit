# Show the answer of a GraphQL query

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

A view that sends one query when it mounts and shows loading, the data, or an error with a retry
button. Also covers a search, a refresh and polling. The API `:work` is declared in
[spec.md](spec.md).

```clojure
(defn project-info [id]
  (r/with-let [project (graphql-api/execute :work :project {:params {:id id}})]
    (let [{:keys [success? data error] :as answer} @project]
      (cond
        (nil? answer) [:p "Loading…"]
        (some? data)  [:div
                       [:h1 (:name data)]
                       (when error [:p {:role "alert"} (:message error)])]
        success?      [:p "Not found."]
        :else         [:div
                       [:p {:role "alert"} (:message error)]
                       [:button {:type "button" :on-click #(graphql-api/execute project)}
                        "Retry"]]))
    (finally (graphql-api/unsubscribe! project))))

(defn project-page [id]
  ^{:key id} [project-info id])

(defn compare-page [id other-id]
  [:<> [project-page id] [project-page other-id]])
```

| `@project` | When |
| --- | --- |
| `nil` | No answer yet. |
| `{:success? true :data {:id "1" :name "…"}}` | Success. `:data` is the value of the query, without its name around it. |
| `{:success? true :data nil}` | The server has no such record. |
| `{:success? false :error {:message "…" :errors […]}}` | Failed with nothing to show. |
| `{:success? false :error {…} :data {…}}` | The server answered in part, or a later refresh failed and `:data` is the last good one. |

`:error` is always a map. `:message` is always a text, `:errors` is the list from the server, and
`:status` is there when the request itself failed: the HTTP status, 0 for a network error, -1 for a
timeout.

## Rules

- **Call `(execute api query opts)` in an `r/with-let` binding, never in the render body.** In the
  body every render sends a request and starts with an empty handle, so the view stays on "Loading…"
  and asks without end.
- **Call `execute` with the handle to ask again**, `(graphql-api/execute project)`. The view that
  holds the handle updates. With the names instead, `(graphql-api/execute :work :project …)`, you get
  a new handle that no view shows.
- To refresh a view from elsewhere, pass it a function or the handle itself, as `:on-saved` in
  [mutation.md](mutation.md) does.
- **Each call has an answer of its own.** So `compare-page` shows two records of one query, and no
  other component can change what a view shows.
- `with-let` does not run again when arguments change. Key the owner, as `project-page` does, or the
  view keeps the first record.
- Variables go into `:params`, a map from argument name to value. A keyword value is sent as its
  name, which is right for an enum.
- Test `(nil? answer)` for loading. `:data` is nil for a record that does not exist.
- Test `data` before `success?`, as the example does, or a failed refresh takes the page away.
- While a later request runs, the handle keeps its value. It does not go back to nil.
- The latest call wins, in any arrival order. Older answers are dropped.
- **An answer always comes.** After 10 seconds without one the call fails with the status -1. Change
  the time with `:timeout` in the spec. Write no timeout of your own.
- Failures are not retried by themselves.
- A query needs no cleanup, so the `finally` is optional here: `unsubscribe!` does nothing for it. It
  is required for a [subscription](subscription.md).
- Render from `@project`. Never copy it into another atom or into app-db. A copy does not follow the
  retry.
- A name that is not in the spec throws at the call:
  `Query, mutation or subscription not found: projets in API: work`.
- An `:accessToken` in the spec is filled in by the library, see [auth.md](auth.md).
- For one answer that views far apart read, see [by-name.md](by-name.md).

## Ask for something else

```clojure
(defn project-search []
  (r/with-let [found (graphql-api/execute :work :search {:params {:text ""}})]
    (let [{:keys [data error]} @found]
      [:div
       [:input {:type "search" :aria-label "Search"
                :on-change #(graphql-api/execute found {:params {:text (.. % -target -value)}})}]
       (when error [:p {:role "alert"} (:message error)])
       [:ul (for [{:keys [id name email]} data]
              ^{:key id} [:li (or name email)])]])))
```

- The results stay until the new ones are there, and typing fast never ends with older ones.
- `:params` is replaced as a whole. Repeat the ones that stay.
- After a call with other `:params` that fails, `:data` is gone. It would belong to something else.
- If a page must not show the previous record while the next one loads, key it instead.

## Ask again every few seconds

```clojure
(defn polled-projects []
  (r/with-let [projects (graphql-api/execute :work :projects)
               timer    (js/setInterval #(graphql-api/execute projects) 30000)]
    [:ul (for [{:keys [id name]} (:data @projects)]
           ^{:key id} [:li name])]
    (finally (js/clearInterval timer))))
```

For data that changes often, use a [subscription](subscription.md).

## Check

- A failed request shows the message and Retry works.
- Open two records quickly one after the other. The second one's page never shows the first.
- Compile and test with the consuming project's own build.
