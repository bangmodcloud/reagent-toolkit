---
name: bmc-reagent-toolkit
description: Implement, review, debug or migrate ClojureScript using bangmod.form, bangmod.http-api, bangmod.router or bangmod.datatable from reagent-toolkit. Use for field validation, form submissions, HTTP and SSE lifecycles, login sessions, bidi and pushy routes, or paginated tables in apps using these libraries.
---

# reagent-toolkit for Reagent apps

Target **0.9.1**. Check the project's dependency version, namespace aliases and existing
registrations first. Preserve the app's endpoint names, payloads, route keys and auth
conventions. Use only the modules the task needs.

```clojure
{:deps {io.github.bangmodcloud/reagent-form     {:mvn/version "0.9.1"}
        io.github.bangmodcloud/reagent-http-api {:mvn/version "0.9.1"}
        io.github.bangmodcloud/reagent-router   {:mvn/version "0.9.1"}}}
```

`reagent-datatable` is **not in 0.9.1**. It ships with the next release. Until then
[install it from a checkout or Git](ref/datatable.md#install).

Reagent 2, re-frame and core.async arrive transitively. The app supplies npm `react` and
`react-dom`, 18 or 19, and `shadow-cljs`.

| Alias in all examples | Namespace |
| --- | --- |
| `http` | `bangmod.http-api.core` |
| `form`, `fields` | `bangmod.form.core`, `bangmod.form.api` |
| `router`, `views` | `bangmod.router.core`, `bangmod.router.views` |
| `dtable` | `bangmod.datatable.core` |
| `r`, `dom` | `reagent.core`, `reagent.dom.client` |
| `a`, `str` | `clojure.core.async`, `clojure.string` |

## Read the reference for the task

These files ship with this skill. Read the matching one before writing code.

| Task | File |
| --- | --- |
| Declare an endpoint, show HTTP or SSE data, send a command, auth hooks, 401 | [ref/http-api.md](ref/http-api.md) |
| Inputs, validation, custom controls, submission, nested fields and rows | [ref/form.md](ref/form.md) |
| Route tables, typed params, links, navigation, route tests | [ref/router.md](ref/router.md) |
| Paginated tables, filtering them, pages from the server, another pagination component | [ref/datatable.md](ref/datatable.md) |
| Login session, app startup, Node tests, clj-kondo, upgrading an older app | [ref/integration.md](ref/integration.md) |

If the project uses another version, read
[older versions](ref/integration.md#older-versions), and let that version's source decide.
Each jar contains it, under `~/.m2/repository/io/github/bangmodcloud/<artifact>/<version>/`.

## Choose the call

| Requirement | Use | Consume |
| --- | --- | --- |
| Show an HTTP response | `(http/execute api ep opts)` | Deref the reaction in render. |
| Show live updates | `(http/execute api ep opts)` on an `:sse` endpoint | Deref the handle in render. Close it on unmount. |
| One request's own result | `(http/raw-execute api ep opts)` | Take once from the channel. |
| A stream with no component owner | `(http/subscribe api ep opts)` | Keep the handle and call `http/unsubscribe!`. |
| Submit a form, or run a command from a button | `(form/create-form-submission f [_ values dispatch] …)` | Pass it as the form's `:on-submit`. |
| Link to a page | `(router/url-for handler :id 42)` | `:href`, or `router/navigate!` from a handler. |
| Resolve a URL in a test | `(router/match-path path)` | Register tables first. |
| Page through a loaded list | `(dtable/create {:data users :row-fetcher #(:data %)})` with what `execute` returned. Leave out `:row-fetcher` if `:data` holds the rows themselves. | `(dtable/table-rows table [row] …)` in `:tbody`, then `[dtable/pagination table]`. |
| Let the server send one page at a time | `(dtable/serverside-data (http/execute api ep {:params …}))` | `(dtable/create {:data users :row-fetcher #(:data %) :pagination pagination})`, then the same. |

## Rules

1. Call `execute`, `create-form`, `create-form-submission` and dtable's `create`,
   `create-pagination` and `serverside-data` in `r/with-let` bindings. In the render body they
   run again on every render. Close an SSE stream in the `finally` of its `with-let`.
2. Render from what `execute` returned: `(:data @x)`. Never copy it into another atom or
   app-db, and never fill one from `:on-message`.
3. Loading means `(nil? @x)` for HTTP and `(zero? (:message-count @x))` for SSE. An SSE
   handle is never nil, and `:data` can legitimately be nil or `false`.
4. Put `(finally (http/unsubscribe! x))` in the `with-let`. It is required for SSE and does
   nothing for HTTP.
5. `with-let` does not rerun when arguments change. Key the owner: `^{:key id} [view id]`.
6. An HTTP reaction follows **every later request to its endpoint**, whatever the params. An
   SSE handle shows **only its own stream**. So one HTTP endpoint cannot show two IDs side by
   side, and calling `execute` again refreshes HTTP but opens a second stream on SSE.
7. Failures are in `:error` on a reaction and in `:data` on a `raw-execute` result.
8. Call a submission's `dispatch` exactly once before the body returns. For async work give
   it the promise.
9. In a form `false` is a value and nil means "not set".
10. Route params are strings unless the pattern is typed. Pages receive no arguments.
11. At startup declare endpoints, set auth hooks and register every route table before
    `router/start!`.

## Canonical code

The references reuse these definitions. They assume error bodies like `{"message": "…"}`, so
adapt `[:response :message]` to the server.

### Endpoints

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail  {:method :get    :uri "/projects/:id"}
   :changes {:method :sse    :uri "/projects/:id/events"}
   :create  {:method :post   :uri "/projects"     :request-format :json}
   :rename  {:method :patch  :uri "/projects/:id" :request-format :json}
   :remove  {:method :delete :uri "/projects/:id" :request-format :json}})
```

### Render with `execute`

The smallest view is the same for HTTP and SSE. Only the endpoint differs.

```clojure
(defn project-name [id]
  (r/with-let [project (http/execute :projects :changes {:path-params {:id id}})]
    [:span (:name (:data @project))]
    (finally (http/unsubscribe! project))))
```

The next two add loading and error states, which do differ.

### HTTP view

```clojure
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
```

### SSE view

Each `changes` frame is the whole project. There is no retry button because the client
reconnects by itself.

```clojure
(defn project-live [id]
  (r/with-let [stream (http/execute :projects :changes {:path-params {:id id}})]
    (let [{:keys [data error message-count connected?]} @stream]
      (cond
        (= "unauthorized" error) [:p "Session ended."]
        (pos? message-count)     [:div
                                  [:h1 (:name data)]
                                  (when-not connected? [:p "Reconnecting…"])]
        error                    [:p {:role "alert"} "Could not connect. Trying again…"]
        :else                    [:p "Loading…"]))
    (finally (http/unsubscribe! stream))))
```

### Form that sends a command

```clojure
(defn request
  "Sends one request. A promise of {:success? true :data body}
   or {:success? false :data error-map}."
  [api ep opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http/raw-execute api ep opts) resolve))))

(defn outcome
  "What a submission dispatches for a result: nil, or an error message. Anything but a string
   is replaced, because dispatch accepts no other type."
  [{:keys [success? data]}]
  (when-not success?
    (let [message (get-in data [:response :message])]
      (if (and (string? message) (not (str/blank? message)))
        message
        "Request failed."))))

(defn required [value]
  (when (str/blank? (str value)) "This field is required."))

(defn text-field [f k {:keys [id label] :as config}]
  [:div
   [:label {:for id} label]
   [:input (fields/register-field f k (merge {:default-value ""} (dissoc config :label)))]
   (when-let [error (fields/get-field-display-error f k)]
     [:p {:role "alert"} error])])

(defn submit-area [f label]
  [:<>
   (when-let [error (fields/get-form-display-error f)]
     [:p {:role "alert"} error])
   [:button {:type "submit" :disabled (boolean (fields/get-is-submitting f))} label]])

(defn rename-form [{:keys [id name]}]
  (r/with-let [f       (form/create-form :rename-project {:initial-values {:name name}})
               rename! (form/create-form-submission f [_ {:keys [name]} dispatch]
                         (dispatch (.then (request :projects :rename
                                                   {:path-params {:id id}
                                                    :params {:name (str/trim name)}})
                                          outcome)))]
    [:form {:on-submit rename! :no-validate true}
     [text-field f :name {:id "rename-name" :label "Name" :validators [required]}]
     [submit-area f "Rename"]]))
```

### Routes and startup

An app with a login needs the [session and startup order](ref/integration.md#session)
instead of this `init!`.

```clojure
(defn home [] [:a {:href (router/url-for :projects/detail :id 42)} "Project 42"])
(defn not-found [] [:h1 "Page not found"])

(defn project-page []
  (when-let [id (:id @router/atom-params)]
    ^{:key id} [project-live id]))

(def routes
  ["" {"/"                [:home home]
       ["/projects/" :id] [:projects/detail project-page]}])

(defonce root (delay (dom/create-root (js/document.getElementById "app"))))

(defn ^:dev/after-load render! []
  (dom/render @root [:main [views/matched-route-panel]]))

(defn init! []
  (router/register-routes routes)
  (router/start! {:default-component not-found})
  (render!))
```

## Check the change

- Forms: invalid input, a failed submit, a double submit, and untouched fields in the payload.
- HTTP reads: switch IDs before the first answer arrives, then a failed refresh.
- Streams: first frame, reconnect, 401, and the connection closing on unmount.
- Routes: round-trip `url-for` through `match-path`, and reload a deep link.
- Tables: filter while on the last page and clear it again, nil data, and a failed request.
- Server pages: count the requests on mount and per change, then a failed page and Previous.
- Compile and test with the consuming project's own build.
