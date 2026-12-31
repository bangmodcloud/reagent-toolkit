# Show the answer of a GraphQL query

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `a` = `clojure.core.async`, `r` = `reagent.core`.

Two views: a list that every caller asks for in the same way, read from the shared slot, and one
record, read from the channel of its own call. Also covers refresh, retry and polling. The API
`:work` is declared in [spec.md](spec.md).

```clojure
(defn error-text
  "`errors` is a list of maps, or one map for an error outside the answer."
  [errors]
  (or (:message (first errors)) "Could not load."))

(defn project-list []
  (r/with-let [load!    #(graphql-api/graphql-query :work :projects)
               _        (load!)
               projects (graphql-api/get-data-reaction :work :query :projects)]
    (let [{:keys [data errors] :as answer} @projects]
      (cond
        (nil? answer) [:p "Loading…"]
        errors        [:div
                       [:p {:role "alert"} (error-text errors)]
                       [:button {:type "button" :on-click #(load!)} "Retry"]]
        :else         [:ul (for [{:keys [id name]} (:projects data)]
                             ^{:key id} [:li name])]))))

(defn project-info [id]
  (r/with-let [result (r/atom nil)
               _      (a/take! (graphql-api/graphql-query :work :project {:id id})
                               #(reset! result %))]
    (let [{:keys [data errors] :as answer} @result
          project (:project data)]
      (cond
        (nil? answer)  [:p "Loading…"]
        errors         [:p {:role "alert"} (error-text errors)]
        (nil? project) [:p "Not found."]
        :else          [:h1 (:name project)]))))

(defn project-page [id]
  ^{:key id} [project-info id])
```

| Answer | When |
| --- | --- |
| `nil` | The slot has no answer yet. A channel never delivers nil for a normal answer. |
| `{:data {:projects […]}}` | Success. The key below `:data` is the query name from the spec. |
| `{:data {…} :errors [{:message "…"}]}` | The query failed, at least in part. |
| `{:errors [{:message "…" :extensions {:status 500}}]}` | The HTTP request failed. The status is 0 for a network error and -1 for a timeout. |
| `{:errors {:message "…"}}` | Over a websocket: the server could not run the query at all. |

## Which one to use

| The query | Read |
| --- | --- |
| Has no variables, or the whole app always passes the same ones | The slot. All readers share one answer and one refresh. |
| Has an ID, a filter or a page number | The channel of the call. |
| Has an ID, and several views show the same record | A slot with `:query-id`, see below. |
| Returns data of the signed-in user, and the app signs out without loading a page | The channel of the call. |

## Rules

- **Call `graphql-query` in an `r/with-let` binding, never in the render body.** In the body every
  render sends a request, and every new answer renders again.
- **The slot holds the answer that arrived last, not the one asked for last.** Ask for project 1,
  then for project 2, and a slow answer for 1 ends in the slot. So a view of one record reads its
  own channel, as `project-info` does. Each channel gets the answer of its own call.
- The slot also keeps the answer from before: a view that mounts again shows the old one until the
  new one arrives. That is wanted for `project-list` and wrong for a record.
- `with-let` does not run again when arguments change. Key the owner, as `project-page` does, or
  the view keeps the first record.
- Test `(nil? answer)` for loading, then `errors`, then the data. A record that does not exist is
  usually `{:data {:project nil}}`, which is neither.
- **`:errors` can be a map.** `(:message (first errors))` is nil then, so always give a fallback
  text. Do not call `(map :message errors)`.
- Take from the channel once. It delivers one answer and never closes.
- The channel may never deliver: an HTTP request has no time limit unless `:impl` has a
  `:timeout`, and a query over a websocket is lost when the connection drops. A view stays on
  "Loading…" then. Leave queries on HTTP with `:supported-operations #{:subscribe}` and set a
  `:timeout`.
- To refresh, call `graphql-query` again and ignore what it returns. Every reader of the slot
  updates. The old answer stays until the new one is there, and a failure replaces it.
- `get-data-reaction` sends nothing. It returns nil for a name that is not declared.
- Variables are a map from argument name to value: `{:id 1 :filter {:open true}}`. A keyword value
  is sent as its name, which is right for an enum.
- A name that is not in the spec throws `Query not found: projets in API: work` at the call.
- Never copy a slot into another atom or into app-db. To read answers from app-db, call
  `(graphql-api/init)` once at startup. It mirrors them to
  `[:_graphql-api :data :work :query :projects]`, and an answer with an id to
  `[:_graphql-api :by-id :work :query :project [:project id]]`.

## One record in several places

```clojure
(defn load-project! [id]
  (graphql-api/graphql-query {:query-id [:project id]} :work :project {:id id}))

(defn project-name [id]
  (r/with-let [project (graphql-api/get-data-reaction {:query-id [:project id]}
                                                      :work :query :project)]
    [:span (get-in @project [:data :project :name] "…")]))
```

- **`:query-id` does not save a request.** Each call sends one. The id only gives the answer a slot
  of its own, and the channel delivers it as well. So one owner calls `load-project!`, in a
  `with-let` binding, and the others only read.
- Put every variable except `:accessToken` into the id, and key the readers when `id` can change.
- **The slot stays until `clear-cache!`**, also after every view has unmounted. Do not make ids from
  a search text or from anything else without end.

## Ask again every few seconds

```clojure
(defn polled-projects []
  (r/with-let [load! #(graphql-api/graphql-query :work :projects)
               _     (load!)
               timer (js/setInterval load! 30000)]
    [project-list]
    (finally (js/clearInterval timer))))
```

For data that changes often, use a [subscription](subscription.md).

## Check

- A failed request shows the message and Retry works.
- Open two records quickly one after the other. The second one's page never shows the first.
- Compile and test with the consuming project's own build.
