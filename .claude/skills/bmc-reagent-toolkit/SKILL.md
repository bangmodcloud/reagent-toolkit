---
name: bmc-reagent-toolkit
description: Implement, review, debug or migrate ClojureScript using bangmod.form, bangmod.http-api or bangmod.router from reagent-toolkit. Use for field validation, form submissions, HTTP and SSE lifecycles, or bidi and pushy routes in apps using these libraries.
---

# reagent-toolkit for Reagent apps

Target **0.9.1**. Check the project's dependency version, namespace aliases and existing
registrations first. Preserve the app's endpoint names, payloads, route keys and auth
conventions. Choose only the modules the task needs.

```clojure
{:deps {io.github.bangmodcloud/reagent-form     {:mvn/version "0.9.1"}
        io.github.bangmodcloud/reagent-http-api {:mvn/version "0.9.1"}
        io.github.bangmodcloud/reagent-router   {:mvn/version "0.9.1"}}}
```

Reagent 2, re-frame and core.async arrive transitively. The app supplies npm `react` and
`react-dom`, 18 or 19, and `shadow-cljs`.

| Task | Artifact | Public namespaces and the aliases used here |
| --- | --- | --- |
| Forms | `reagent-form` | `bangmod.form.core` as `form`, `bangmod.form.api` as `fields` |
| Requests and SSE | `reagent-http-api` | `bangmod.http-api.core` as `http` |
| Navigation | `reagent-router` | `bangmod.router.core` as `router`, `bangmod.router.views` as `views` |

Examples also use `reagent.core` as `r`, `reagent.dom.client` as `dom`,
`clojure.core.async` as `a` and `clojure.string` as `str`. They build on each other.

This file is written to be enough on its own in a project that only has the jars. For
more detail, fetch a guide. These are not files in the project you are working in:

- <https://raw.githubusercontent.com/bangmodcloud/reagent-toolkit/main/docs/form.md>
- <https://raw.githubusercontent.com/bangmodcloud/reagent-toolkit/main/docs/http-api.md>
- <https://raw.githubusercontent.com/bangmodcloud/reagent-toolkit/main/docs/router.md>

The guides on `main` describe the newest release. If the project uses another version,
its source decides. Each jar contains it, under
`~/.m2/repository/io/github/bangmodcloud/<artifact>/<version>/`.

## Select the operation

| Requirement | Use | Consume |
| --- | --- | --- |
| Render an HTTP response | `(http/execute api ep opts)` | Deref a reaction. It also follows later requests to this endpoint. |
| Render live updates | `(http/execute api ep opts)` on `:sse` | Deref this stream's handle and close it on unmount. |
| One command result or independent concurrent HTTP calls | `(http/raw-execute api ep opts)` | Take one result per channel with `a/take!` or `a/<!` inside `go`. |
| Manage SSE outside a view | `(http/subscribe api ep opts)` | Retain the handle and call `http/unsubscribe!` when ownership ends. |
| Observe existing shared state | `(http/get-data-reaction api ep)` | Deref without firing. Check the scope rules below. |
| Submit a form, or run a command from a button | `(form/create-form-submission f [_ values dispatch] body…)` | Pass the result as the form's `:on-submit`. Dispatch once synchronously, with a promise for async work. |
| Resolve a URL in a test or a handler | `(router/match-path path)` | Register tables first. `start!` is not needed. |

## HTTP and SSE

### Declare endpoints

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail  {:method :get    :uri "/projects/:id"}
   :changes {:method :sse    :uri "/projects/:id/events"}
   :create  {:method :post   :uri "/projects"     :request-format :json}
   :rename  {:method :patch  :uri "/projects/:id" :request-format :json}
   :remove  {:method :delete :uri "/projects/:id" :request-format :json}})

(http/defapi :session {:base-url "/api"}
  {:login   {:method :post :uri "/login"   :request-format :json :with-credentials true}
   :refresh {:method :post :uri "/refresh" :request-format :json :with-credentials true}})
```

`defapi` registers at run time, so require its namespace at startup. Calling an undeclared
endpoint throws "Endpoint not found". Hot reload retains removed endpoints until a full
reload. `:_options` is reserved.

| Endpoint key | Meaning |
| --- | --- |
| `:uri`, `:method` | `:get` (default), `:post`, `:put`, `:patch`, `:delete` or `:sse`. Confirm the server supports it. `:base-url` is prepended as is. |
| `:request-format` | `:json`, `:url`, `:transit` or `:raw`. Required for every HTTP method except GET, **even an empty DELETE**, unless the call passes `:body`. |
| `:response-format` | `:json` (default, keyword keys), `:text`, `:transit` or `:raw`. With `:json` **an empty body is a failure**, whether 200, 201 or 202. Only 204 succeeds, with nil data. Use `:text` if the server answers otherwise. |
| `:timeout` | Milliseconds, 10000 by default. Ignored by SSE. |
| `:with-credentials` | `true` sends cookies cross-origin, on requests and streams. |

Options are optional in `execute`, `raw-execute` and `subscribe`.

| Call option | Meaning |
| --- | --- |
| `:path-params` | Fills `:id` placeholders, percent-encoded. |
| `:params` | Query data for GET and SSE, body data for writes. Without it a `:json` write sends `null`, so pass `{}` if the server wants an object. |
| `:headers` | HTTP only. An explicit `:authorization` replaces the injected token. |
| `:body` | Prebuilt body that bypasses `:params` and the format. For multipart pass `{:body (doto (js/FormData.) (.append "file" file))}` and leave Content-Type unset. |

### Render a request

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
                             "Retry"]]))))
```

| `@result` | When |
| --- | --- |
| `nil` | Not answered yet. Test this for loading, not `:data`. |
| `{:success? true :data body}` | Success. |
| `{:success? false :error {:status 404 :response body}}` | Failure. `:error` is a cljs-ajax map, and a network error has no `:response`. After a failed refresh the last good `:data` is still there. |

The error body is the server's own. These examples assume `{"message": "…"}`, so change
`[:response :message]` to match.

Execute in a `with-let` binding, never in the render body, which would send a request on
every render. Deref in render. Avoid copying the latest response into another atom or
app-db. Failed requests are not retried: `execute` again from a handler, and the existing
reaction follows.

### Render a stream

This example assumes each `:changes` frame contains a project map with `:name`.

```clojure
(defn project-live [id]
  (r/with-let [stream (http/execute :projects :changes {:path-params {:id id}})]
    (let [{:keys [error message-count data connected?]} @stream]
      (cond
        (= "unauthorized" error) [:p "Session ended."]
        (= "HTTP 404" error)     [:p "There is no such project."]
        (pos? message-count)     [:div [:h1 (:name data)]
                                  (when-not connected? [:p "Reconnecting…"])]
        error                    [:p {:role "alert"} "Could not connect. Trying again…"]
        :else                    [:p "Loading…"]))
    (finally (http/unsubscribe! stream))))
```

- The handle always derefs to a map. It starts with `:connected? false`, `:data nil`,
  `:message-count 0` and `:error nil`, so test `:message-count` for loading, not the handle.
- `:error` is a string: `"HTTP <status>"`, `"connection lost"` or `"unauthorized"`. Only
  `"unauthorized"` is final. After every other error, a 404 included, the client keeps
  reconnecting until the stream is closed. The last `:data` stays through an error, so
  check the errors that should hide it first. A successful open sets `:error` to nil.
- Always clean up streams. `unsubscribe!` cancels reconnects, tolerates nil and
  repeated calls, and has no effect on HTTP reactions.
- Key the owner by changing inputs, e.g. `^{:key id} [project-live id]`, or
  `^{:key [user-id id]}` if it can stay mounted across a login.
- Put a Suspense boundary around suspending children inside the owner. A discarded
  first render can leak a stream because it never unmounts.

Stream options, for `execute` and `subscribe`, are `:path-params`, `:params` and these.

| Option | Behavior |
| --- | --- |
| `:events` | Named events to deliver. Replaces the default `["changed"]`. Unnamed events and `"message"` always arrive. `"reconnect"` is reserved. |
| `:on-open` | `(fn [])`, on every connection, reconnects included. |
| `:on-message` | `(fn [data])`, after the handle updates. For side effects, not for copying data. |
| `:on-error` | `(fn [message])`, with the `:error` string. |

### Match state lifetime to the UI

- **HTTP** groups by `[api ep]` across all params and callers. A new `execute`
  reaction hides older answers. Only the latest request sent can publish its answer.
  Later `execute` and `raw-execute` calls update existing reactions. So one GET endpoint
  cannot show two IDs side by side. Take each result from its own `raw-execute` channel or
  use separate SSE handles if the server provides streams.
- **SSE** state belongs to its handle. Reconnects retain the count and data.
- **Shared endpoint state** from `get-data-reaction` or the optional `(http/init)`
  mirror at `[:_http-api :data api ep]` can expose an earlier user's HTTP response
  even after failure. SSE shared state follows the newest open handle and becomes
  nil when none remain. Prefer passing the owner's value to children. Never gate
  mounting the owner on an empty shared value.

### Use one result

Never take from `execute`, and never use `raw-execute` on SSE. Both throw. `raw-execute`
puts the failure map in `:data`, where `execute` uses `:error`. These two helpers are all
a form needs.

```clojure
(defn request
  "Sends one request. A promise of {:success? true :data body}
   or {:success? false :data error-map}."
  [api ep opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http/raw-execute api ep opts) resolve))))

(defn outcome
  "What a form submission dispatches for a result: nil, or an error message."
  [{:keys [success? data]}]
  (when-not success?
    (or (get-in data [:response :message]) "Request failed.")))
```

A command updates only its own endpoint. Rely on a stream for what it changed when the
server publishes it. For HTTP-only reads, `execute` the read again after it succeeds.

### Respect the server contract

- A stream is a GET returning 200 with `text/event-stream`. Data is parsed JSON with
  keyword keys, or the raw string. Each frame replaces `:data`, so a list feed must send
  the whole list. Confirm the server sends a snapshot on every connect, or replays missed
  events via `Last-Event-ID`. Otherwise updates during a gap are lost.
- Let the client reconnect. Backoff doubles from 1 s to 30 s with `retry:` as a
  floor. A `reconnect` event reopens without an error, refreshing first only for
  `{"reason":"token-stale"}`.
- Cross-origin streams need `Authorization` and `Last-Event-ID` allowed by CORS.

### Authenticate

Register each hook once at startup. See the [session example](#session).

- `(http/set-auth-token-provider! f)` takes a zero-arg token getter. It is read for every
  request, retry and stream open, and adds `Authorization: Bearer <token>`. When it returns
  nil no header is sent. For another
  header use `(http/set-auth-token-injector! (fn [request token] …))`, which returns the
  request map with `:headers`, `:params` and `:uri`. Passing nil restores the default.
- `(http/set-token-stale-handler! f)` handles a 401 whose parsed body has
  `reason: "token-stale"`. `f` takes no args and returns a core.async channel that delivers
  or closes **even on failure**. Concurrent stale callers share one call and all wait on it.
  A promise is treated as already complete. Avoid throws. The refresh request carries the
  stale token too, so its endpoint must ignore that header. If it answered `token-stale`,
  every caller would hang.
- HTTP then retries once, resending the same `:params` or `:body`. A second `token-stale`
  goes to the caller only. SSE reopens on the backoff, and without a handler it keeps
  reopening with the refused token.
- `(http/set-unauthorized-handler! f)` receives the failed result of every other 401,
  **a rejected login included**. It runs before HTTP delivers the same failure to its
  caller. SSE ends.
- On a `:text` or `:raw` endpoint the reason is not parsed, so a `token-stale` 401 counts
  as the end of the session. Use `:json` where the server can answer `token-stale`.

## Forms

### Build a form

```clojure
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

- Create the form and its handler once per owner, in `with-let`. `:initial-values` is a
  map or something dereferenceable holding one. The ID registers the form globally for
  `(form/get-form id)`. Reusing an ID replaces that entry without updating existing
  references, so give repeated forms distinct IDs such as `(str "ship-" id)`.
- `register-field` returns input props. Call it in render, on every render. Other config
  keys pass through to the element, such as `:type`, `:class`, `:rows` and `:placeholder`.
  `:type` defaults to `"text"`, which is harmless on `:select` and `:textarea`. `:id`
  defaults to the field name, so set it when two forms on a page share a name.
- `:no-validate true` stops the browser's own checks, e.g. for `:type "email"`, from
  blocking the submit before the validators run.
- There is no reset function. To clear a form, give its component a new `:key`.
- Server errors have one place, the form-level message. They cannot be set on a field.

| Event | What the default handler does |
| --- | --- |
| Focus | Touches the field **and validates it**. An empty required field shows its error at once. |
| Change | Stores `event.target.value`, touches and validates. |
| Blur | Validates again. |

`:on-focus`, `:on-change` and `:on-blur` in the config replace these. Validators take the
raw value and return nil or an error string. First non-nil wins. Return nil, not `false`,
for a valid value. Each render replaces them, so they may close over live data. To compare
fields, read the other with `get-raw-field-value` or dispatch a message from the submit body.

### Know which value you read

| Getter | Result |
| --- | --- |
| `(fields/get-field-display-value f k)` | The first that is not nil: stored, initial, `:default-value`. `false` counts. |
| `(fields/get-raw-field-value f k)` | Stored value only. Nil until touched. |
| `(fields/get-form-values f)` | Map of stored values. Untouched fields are nil. |

The first touch stores the initial or default value, and a submit touches every registered
field, so the submission body gets them. Keys of `:initial-values` with no registered
field are not submitted. `:default-value ""` keeps an untouched text field from
submitting nil, on which `str/trim` throws. DOM inputs store strings, with `:type "number"`
and in a `:select` too. Parse them in the submit body.

Storing nil in a field with an initial value displays the initial value again while nil is
submitted. Use another value, such as `""`, for a field the user can clear.

A checkbox reads `target.checked`. `:default-value false` makes an untouched box submit
`false`, and an initial value of `true` starts it ticked. This needs 0.9.1, see
[older versions](#migrate-an-older-app).

```clojure
(defn checkbox [f k label]
  [:label
   [:input (fields/register-field f k
             {:type "checkbox"
              :default-value false
              :checked (fields/get-field-display-value f k)
              :on-change #(fields/change-field-value f k (.. % -target -checked))})]
   label])

(defn preferences []
  (r/with-let [f     (form/create-form :preferences {:initial-values {:news true}})
               save! (form/create-form-submission f [_ {:keys [news role]} dispatch]
                       (js/console.log news role)
                       (dispatch nil))]
    [:form {:on-submit save!}
     [checkbox f :news "Send me news"]
     [:select (fields/register-field f :role {:default-value "viewer"})
      [:option {:value "viewer"} "Viewer"]
      [:option {:value "editor"} "Editor"]]
     [submit-area f "Save"]]))
```

A date picker or another control that passes its value directly takes
`:on-change #(fields/change-field-value f :date %)`. A file input stores the `File` but
cannot take a `:value` prop.

```clojure
(defn file-input [f k]
  [:input (-> (fields/register-field f k
                {:type "file"
                 :on-change #(fields/change-field-value f k (aget (.. % -target -files) 0))})
              (dissoc :value))])
```

### Submit exactly once

The macro takes exactly three bindings, each may destructure. It prevents default, touches
and validates all fields, and skips the body on errors or an in-flight submission. Call its
local `dispatch` exactly once **before returning**, including every conditional branch.

- Pass nil for success, a string for failure or a promise resolving to either. Dispatch the
  promise itself. A later callback is too late to call `dispatch`.
- Keep a fallback for network failures and null messages. Nil would report success.
- Missing, duplicate or invalid outcomes, exceptions and rejected promises mark
  failure and throw or reject. Keep `[:success]` and `[:failed msg]` for the
  lower-level `fields/handle-submit` callback that returns a result or read port.

To use the response, do it in `.then` and still return the outcome. The route comes from
the [router table](#router).

```clojure
(defn new-project []
  (r/with-let [f       (form/create-form :new-project)
               create! (form/create-form-submission f [_ {:keys [name]} dispatch]
                         (dispatch
                           (.then (request :projects :create {:params {:name (str/trim name)}})
                                  (fn [{:keys [success? data] :as result}]
                                    (when success?
                                      (router/navigate!
                                        (router/url-for :projects/detail :id (:id data))))
                                    (outcome result)))))]
    [:form {:on-submit create! :no-validate true}
     [text-field f :name {:id "new-name" :label "Name" :validators [required]}]
     [submit-area f "Create"]]))
```

A command button is a form without fields. It gets the same error and in-flight handling.

```clojure
(defn remove-button [id]
  (r/with-let [f       (form/create-form (str "remove-" id))
               remove! (form/create-form-submission f [_ _ dispatch]
                         (dispatch (.then (request :projects :remove {:path-params {:id id}})
                                          outcome)))]
    [:form {:on-submit remove!}
     [submit-area f "Delete"]]))
```

### Nest fields

`form/FieldGroup` and `form/FieldArray` take `{:form parent :name k}` and a child
function. The parent can be a form or its registry keyword. Register inputs on
the child forms. Nested validation blocks parent submission.

```clojure
(defn order-fields [order]
  [:<>
   [form/FieldGroup {:form order :name :billing}
    (fn [billing]
      [text-field billing :city {:id "billing-city" :label "City"}])]
   [form/FieldArray {:form order :name :items}
    (fn [add! remove-at! rows]
      [:div
       (doall
         (map-indexed
           (fn [i row]
             ^{:key (goog/getUid row)}
             [:div
              [text-field row :title {:id (str "item-" (goog/getUid row)) :label "Item"
                                      :validators [required]}]
              [:button {:type "button" :on-click #(remove-at! i)} "Remove"]])
           rows))
       [:button {:type "button" :on-click #(add!)} "Add item"]])]])
```

- Submits as `{:billing {:city "…"} :items [{:title "…"}]}`, with `:items []` when there are
  no rows. `:initial-values` on the parent has the same shape.
- Key rows by the row form as above, not by index. `(add! m)` appends a row with the map's
  values already touched. `(add!)` appends an empty one.
- Rows grow to match initial entries. With `:element-removal-strategy :both`
  (default), only call `(remove-at! i)`. With `:element-only`, also remove entry
  `i` from the reactive source synchronously in the same handler.

### Other operations

All take the form first. Getters return values. Read them in the component that displays
them, so a keystroke re-renders only that component.

- `(fields/validate-all-fields f)` touches all fields and returns the first error or nil,
  e.g. before the next wizard step. `(fields/get-all-fields-errors f)` returns
  `{:field k :error message}` entries.
- `(fields/deregister-fields f k)`, or a collection of keys, excludes hidden fields from
  validation and submission. **Unmounting does not**, so a hidden required field, group or
  array still blocks the submit. Deregister it in the handler that hides it. Showing it
  again registers it again.
- `(fields/touch f k)`, `(fields/validate-field f k)`, `(fields/get-initial-values f)`.
- If clj-kondo reports unresolved symbols in `create-form-submission`, add
  `{:linters {:unresolved-symbol {:exclude [(bangmod.form.core/create-form-submission)]}}}`
  to `.clj-kondo/config.edn`.

## Session

This signs in, refreshes, remembers where the person was and checks for an existing session
at boot. It assumes the server answers `{"token": "…"}` and keeps the refresh cookie. Adapt
both. `:login` is a route in the [table below](#router).

```clojure
(defonce token (atom nil))
(defonce return-to (atom nil))
(defonce session-checked? (r/atom false))

(defn here []
  (str js/window.location.pathname js/window.location.search))

(defn at-login? []
  (= :login (:handler (router/match-path (here)))))

(defn accept-token! [{:keys [success? data]}]
  (when success?
    (reset! token (:token data))))

(defn refresh-token! []
  (a/go
    (accept-token! (a/<! (http/raw-execute :session :refresh)))
    true))

(defn session-over! [_result]
  (reset! token nil)
  (when-not (at-login?)
    (reset! return-to (here))
    (router/navigate! :login)))

(defn enter-app! []
  (let [path @return-to]
    (reset! return-to nil)
    (router/navigate! (or path :home))))

(defn check-session! []
  (a/go
    (when (and (accept-token! (a/<! (http/raw-execute :session :refresh)))
               (at-login?))
      (enter-app!))
    (reset! session-checked? true)))

(defn login-page []
  (r/with-let [f      (form/create-form :login)
               login! (form/create-form-submission f [_ {:keys [email password]} dispatch]
                        (dispatch
                          (.then (request :session :login
                                          {:params {:email email :password password}})
                                 (fn [result]
                                   (when (accept-token! result) (enter-app!))
                                   (outcome result)))))]
    [:form {:on-submit login! :no-validate true}
     [text-field f :email {:id "email" :label "Email" :type "email" :validators [required]}]
     [text-field f :password {:id "password" :label "Password" :type "password"
                              :validators [required]}]
     [submit-area f "Sign in"]]))
```

- `refresh-token!` leaves the token alone when the refresh fails, so a network error does not
  sign the person out. A refused refresh is a 401 and reaches `session-over!` by itself.
- `at-login?` keeps a rejected login from overwriting `return-to`.

## Router

```clojure
(defn home [] [:a {:href (router/url-for :projects/new)} "New project"])
(defn not-found [] [:h1 "Page not found"])

(defn project-page []
  (when-let [id (:id @router/atom-params)]
    ^{:key id} [project-live id]))

(def routes
  ["" {"/"         [:home home]
       "/login"    [:login login-page]
       "/projects" [["/new"    [:projects/new new-project]]
                    [["/" :id] [:projects/detail project-page]]]}])
```

- Use `[pattern matched]`. A matched value is a map, an ordered vector of route
  pairs or a `[handler-keyword component]` leaf. Put literals before overlapping
  captures, in a vector. First registered table that matches wins. Page components
  receive no args.
- Duplicate names throw in development and log then replace the component in production.
  Reload the page after editing tables, since registering again counts as a duplicate.
- Read `@router/atom-matched-route` (the handler keyword, `:default` when nothing matches),
  `@router/atom-params` and `@router/atom-query-params`. A change of params or query alone
  updates these and keeps the page mounted, so key whatever must restart. `[long :id]` in a
  pattern captures a number, otherwise values are strings. `start!` mirrors the match to
  app-db at `[:_router :matched-route]`.
- `(router/url-for :projects/detail :id 42 {:query {:tab "logs"}})` builds a link. Params
  and query are optional. A missing path param throws, but **an unknown handler returns
  `""`**, so a typo gives a link that goes nowhere. Cover links in a test.
- `navigate!` takes one keyword or a path, which may have a query string. For a route with
  params pass it a `url-for` result. It always adds a history entry. Call it from handlers
  or lifecycle callbacks after `start!`, never during render.
- The router takes over clicks on same-origin links. Add `:data-pushy-ignore "true"` to
  links for files and pages outside the app. The server must answer deep links with the
  app's HTML (`:push-state/index "index.html"` under shadow-cljs `:dev-http`).

## Start the app

The order matters. Endpoints, auth hooks and every route table come before `start!`, which
matches the current URL. The session check navigates, so it comes after.

```clojure
(defn app []
  (if (or @session-checked? (= :login @router/atom-matched-route))
    [:main [views/matched-route-panel]]
    [:p "Checking your session…"]))

(defonce root (delay (dom/create-root (js/document.getElementById "app"))))

(defn ^:dev/after-load render! []
  (dom/render @root [app]))

(defn init! []
  (http/set-auth-token-provider! (fn [] @token))
  (http/set-token-stale-handler! refresh-token!)
  (http/set-unauthorized-handler! session-over!)
  (router/register-routes routes)
  (router/start! {:default-component not-found})
  (check-session!)
  (render!))
```

Call `init!` once, as the build's `:init-fn`. With one table per feature, call
`register-routes` for each before `start!`.

## Test under Node

- `(router/match-path "/projects/42?tab=logs")` returns
  `{:handler :projects/detail :route-params {:id "42"} :query-params {:tab "logs"}}`,
  empty maps for absent params and nil on no match. It needs `register-routes`, not
  `start!` or a browser. Round-trip `url-for` through it.
- The route registry is global and has no public reset. Use unique handler names and
  register once. `(router/registration-report)` returns `:routed`, `:registered`,
  `:duplicates`, `:orphan-routes` and `:orphan-registrations`. It checks names. Only
  `match-path` detects overlapping patterns.
- `bangmod.http-api.core`, and so every view that requires it, fails to load under Node with
  "Cannot find module 'xmlhttprequest'". Add it with `npm install --save-dev xmlhttprequest`
  to load the app's route tables in a Node test.
- These pure functions load without it, to pin the server's contract. Avoid every other
  internal namespace.

| Function | Result |
| --- | --- |
| `(bangmod.http-api.sse/stream-url base-url uri path-params params)` | URL a stream opens. |
| `(bangmod.http-api.sse/response-action status content-type reason)` | `:open`, `:reload-token`, `:session-over` or `:backoff`. |
| `(bangmod.http-api.retry/token-stale-401? result)` | Does this failed result trigger a token refresh? |
| `(bangmod.http-api.retry/session-over-401? result)` | Is it any other 401? |
| `(bangmod.http-api.retry/reload-before-reopen? reason)` | True only for `"token-stale"`. |

## Migrate an older app

- **Before 0.3.0.** `execute` returned a channel. Replace takes on it with `raw-execute`.
  Replace `form/make-api` with form-first `fields/*` functions.
- **Before 0.7.0.** Late answers could overwrite newer ones. Code that read two concurrent
  calls from one reaction needs a `raw-execute` channel for each.
- **Before 0.9.0.** Streams shared state per endpoint. Remove atoms filled from
  `:on-message`, and remove a `:message-count` or `:error` noted at mount to skip old
  values. Each handle now starts empty, so `(pos? (:message-count @stream))` is enough.
  Never compare counts across streams. Change `(nil? @stream)` to a `:message-count` test.
  A remounted HTTP view shows loading again, not the last answer.
- **Before 0.9.1.** Forms skipped `false` as if it were nil, so a box with an initial `true`
  could not be unticked on screen, and an initial `false` under `:default-value true`
  submitted `true`. If the app cannot upgrade, keep `true` out of `:initial-values` and
  `:default-value`: store it with `(fields/change-field-value f k true)` after `create-form`
  and read `:checked` from `get-raw-field-value`.

## Check the change

- Exercise the cases affected by the edit. For forms check invalid input and
  failed submits. For reads switch IDs before a response arrives. For streams
  check first frame, reconnect, unauthorized state and cleanup. For routing
  round-trip `url-for` through `match-path`.
- Use the consuming project's build. In the toolkit checkout run the test and
  `lib-check` commands in `README.md`.
