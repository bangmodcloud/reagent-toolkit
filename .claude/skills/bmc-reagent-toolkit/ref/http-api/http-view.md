# Show an HTTP response

Aliases: `http` = `bangmod.http-api.core`, `r` = `reagent.core`, `a` = `clojure.core.async`.

A view that sends one request when it mounts and shows loading, the data, or an error with a
retry button. Also covers refreshing a mounted view, changing its query, and showing several IDs
of one endpoint at once.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail {:method :get :uri "/projects/:id"}
   :search {:method :get :uri "/projects"}
   :card   {:method :get :uri "/projects/:id"}})

(defn project-info [id]
  (r/with-let [opts   {:path-params {:id id}}
               result (http/execute :projects :detail opts)]
    (let [{:keys [success? data error] :as response} @result]
      (cond
        (nil? response)    [:p "Loading…"]
        (or success? data) [:div
                            [:h1 (:name data)]
                            (when-not success? [:p "Could not refresh. This may be out of date."])]
        :else              [:div
                            [:p {:role "alert"}
                             (or (get-in error [:response :message]) "Could not load.")]
                            [:button {:type "button"
                                      :on-click #(http/execute :projects :detail opts)}
                             "Retry"]]))
    (finally (http/unsubscribe! result))))

(defn project-page [id]
  ^{:key id} [project-info id])
```

The error text assumes bodies like `{"message": "…"}`. Adapt `[:response :message]` to the server.

| `@result` | When |
| --- | --- |
| `nil` | No answer since this `execute`. |
| `{:success? true :data body}` | Success. `:data` is nil for a 204. |
| `{:success? false :error error-map}` | Failed with nothing to fall back on. |
| `{:success? false :error error-map :data body}` | A later refresh failed. `body` is the last good one. |

`error-map` comes from cljs-ajax, for example `{:status 404 :failure :error :response {…}}`,
`{:status -1 :failure :timeout}` or `{:status 0 :failure :failed}`.

## Rules

- **Call `execute` in the `r/with-let` binding, never in the render body.** In the body it runs on
  every render. Each run sends a request and returns a new, empty reaction, so the view stays on
  "Loading…" and requests in a loop.
- Render straight from `(:data @result)`. Never copy it into another atom or app-db. A copy does
  not follow the retry or a later refresh, and it can show the previous ID's data.
- Loading is `(nil? @result)`. Do not test `:data`. It is nil after a 204 and absent after a first
  failure, so the view would load forever.
- A failure is in `:error`. `:response` is nil or absent for a network error, a timeout and a body
  that does not parse, so always give a fallback text.
- After a failed refresh the last good `:data` stays beside `:error`, with `:success? false`. Test
  `success?` as well as `data`, as the example does, or an old body shows as if it were current.
- An HTTP request needs no cleanup, so `(finally (http/unsubscribe! result))` is optional here: it
  does nothing for an HTTP reaction. It is required when the endpoint is `:sse`. The examples keep
  it so that one view shape serves both kinds. Only the loading and error tests differ, see
  [sse-view.md](sse-view.md). Unmounting does not cancel the request.
- `with-let` does not rerun when arguments change. Key the owner: `^{:key id} [project-info id]`.
  Without the key the view keeps the first ID's data. Use `^{:key [user-id id]}` if the parent
  can stay mounted across a login, or the view keeps the previous user's data.
- The reaction starts nil and never shows an answer from before its own call, such as another
  ID's or another user's. This holds even when its own request fails.
- The reaction follows **every later request to its endpoint**, by any caller, with any params,
  `raw-execute` included. So calling `execute` again from a handler refreshes this view. Discard
  what that call returns. Retry buttons, refreshes and search boxes rely on this. On an `:sse`
  endpoint the same call opens a second stream instead.
- While a later request runs, the reaction keeps its value. It does not go back to nil.
- Only the latest request sent to an endpoint publishes its answer. Older answers are dropped in
  any arrival order.
- Failures are not retried automatically, except after a stale token. See [auth.md](auth.md).
- The endpoint **name** is the unit of sharing. Two names with the same `:uri` do not affect each
  other. So one endpoint cannot show two IDs side by side. See the last section.

## Change the query of a mounted view

Later requests reach the first reaction and the latest request wins, so typing fast is safe.

```clojure
(defn project-search []
  (r/with-let [search! #(http/execute :projects :search {:params {:q %}})
               result  (search! "")]
    [:div
     [:input {:type "search" :aria-label "Search"
              :on-change #(search! (.. % -target -value))}]
     [:ul (for [{:keys [id name]} (:data @result)]
            ^{:key id} [:li name])]]
    (finally (http/unsubscribe! result))))
```

Leave a param without a value out of `:params`. A GET sends nil as the text `null`, so
`{:params {:q nil}}` asks for `q=null`. The previous results stay on screen until the new answer
arrives. If the screen must not show the
previous ID's data while loading, key the owner instead.

## Refresh after a command

A command updates only its own endpoint. If a stream publishes the change, do nothing. Otherwise
call `(http/execute :projects :detail {:path-params {:id id}})` once the command has succeeded and
discard what it returns. `project-info` updates. A complete command is in
[commands.md](commands.md).

## Show several IDs of one endpoint

Give each instance its own result from `raw-execute`. **This is the only case where a view keeps
a response in a local atom.** Use an endpoint name of its own, here `:card`, or these requests
also update every mounted `:detail` reaction. A failure is in `:data` here, not in `:error`.

```clojure
(defn project-card [id]
  (r/with-let [result (r/atom nil)
               _      (a/take! (http/raw-execute :projects :card {:path-params {:id id}})
                               #(reset! result %))]
    (let [{:keys [success? data] :as response} @result]
      (cond
        (nil? response) [:p "Loading…"]
        success?        [:h2 (:name data)]
        :else           [:p {:role "alert"} "Could not load."]))))
```

## Check

- Switch IDs before the first answer arrives, then make a refresh fail.
- Compile and test with the consuming project's own build.
