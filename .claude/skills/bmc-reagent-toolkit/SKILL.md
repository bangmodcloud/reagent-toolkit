---
name: bmc-reagent-toolkit
description: Implement, review, debug or migrate ClojureScript using bangmod.form, bangmod.http-api or bangmod.router from reagent-toolkit. Use for field validation, form submissions, HTTP and SSE lifecycles, or bidi and pushy routes in apps using these libraries.
---

# reagent-toolkit for Reagent apps

Target **0.9.0**. Check the project's dependency version, namespace aliases and existing
registrations first. Use the source for the installed version to resolve differences.
Preserve the app's endpoint names, payloads, route keys and auth conventions. Choose
only the modules the task needs.

| Task | Artifact under `io.github.bangmodcloud/` | Public namespaces and example aliases |
| --- | --- | --- |
| Forms | `reagent-form` | `bangmod.form.core` as `form`, `bangmod.form.api` as `fields` |
| Requests and SSE | `reagent-http-api` | `bangmod.http-api.core` as `http` |
| Navigation | `reagent-router` | `bangmod.router.core` as `router`, `bangmod.router.views` as `views` |

Examples use `reagent.core` as `r` and `clojure.core.async` as `a`. Consult the relevant
guide under `docs/` or the matching release of
[reagent-toolkit](https://github.com/bangmodcloud/reagent-toolkit) for full examples.

## Select the operation

| Requirement | Use | Consume |
| --- | --- | --- |
| Render an HTTP response | `(http/execute api ep opts)` | Deref a reaction. It also follows later requests to this endpoint. |
| Render live updates | `(http/execute api ep opts)` on `:sse` | Deref this stream's handle and close it on unmount. |
| One command result or independent concurrent HTTP calls | `(http/raw-execute api ep opts)` | Take one result per channel with `a/take!` or `a/<!` inside `go`. |
| Manage SSE outside a view | `(http/subscribe api ep opts)` | Retain the handle and call `http/unsubscribe!` when ownership ends. |
| Observe existing shared state | `(http/get-data-reaction api ep)` | Deref without firing. Check the scope rules below. |
| Submit a form | `(form/create-form-submission f [_ values dispatch] body…)` | Dispatch once synchronously, passing a promise for async work. |
| Resolve a URL in a test | `(router/match-path path)` | Register tables first. Skip `start!`. |

## HTTP and SSE

Read `docs/http-api.md` for endpoint options, uploads, auth and the server contract.

1. Locate `(http/defapi api {:base-url base} endpoints)`. Require its namespace at
   startup. A missing declaration throws. `:_options` is reserved. Hot reload retains
   removed endpoints until a full reload.
2. Confirm the server supports the selected method. `:get` is the default. For
   `:post`, `:put`, `:patch` and `:delete`, supply `:request-format` (`:json`, `:url`,
   `:transit`, `:raw`) even for an empty DELETE unless sending a prebuilt `:body`.
   `:response-format` defaults to `:json` with keyword keys. Alternatives are `:text`,
   `:transit` and `:raw`. Empty JSON on 200 fails. A 204 succeeds with nil data.
3. Pass `:path-params` for encoded `:id` placeholders. `:params` is query data for
   GET/SSE and body data for writes. HTTP accepts `:headers`. For multipart use
   `{:body (doto (js/FormData.) (.append "file" file))}`. Omit Content-Type and
   let the browser set the boundary. `:body` bypasses `:params` and the format.

### Load data once per mount

Adapt this declaration to the app's API. The examples below assume each
`:changes` frame contains a project map with `:name`.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail  {:method :get :uri "/projects/:id"}
   :changes {:method :sse :uri "/projects/:id/events"}
   :rename  {:method :patch :uri "/projects/:id" :request-format :json}})

(defn project-live [id]
  (r/with-let [stream (http/execute :projects :changes {:path-params {:id id}})]
    (let [{:keys [error message-count data connected?]} @stream]
      (cond
        (= "unauthorized" error) [:p "Session ended."]
        (pos? message-count)     [:div (:name data)
                                  (when-not connected? [:span "Reconnecting…"])]
        error                    [:p error]
        :else                    [:p "Loading…"]))
    (finally (http/unsubscribe! stream))))
```

- Start a view's read in a `with-let` binding. Deref in render. Avoid copying the
  latest response into another atom or app-db. Trigger retries in handlers.
- Key the owner by changing inputs, e.g. `^{:key [user-id id]} [project-live id]`.
  Put a Suspense boundary around suspending children inside the owner. A discarded
  first render can leak a stream because it never unmounts.
- Always clean up streams. `unsubscribe!` cancels reconnects, tolerates nil and
  repeated calls, and has no effect on HTTP reactions.
- For HTTP, check `(nil? @result)` for loading, then `:success?`. Read success
  from `:data` and failure from `:error` (a cljs-ajax map). A failed refresh can
  retain successful data. For `raw-execute` the failure map is in `:data`.
  Never take from `execute` or use `raw-execute` on SSE.

### Match state lifetime to the UI

- **HTTP** groups by `[api ep]` across all params and callers. A new `execute`
  reaction hides older answers. Only the latest request sent can publish its answer.
  Later `execute` and `raw-execute` calls update existing reactions. Reuse that for
  retry. For two IDs side by side, take each HTTP result from its own channel or
  use separate SSE handles if the server provides streams.
- **SSE** starts with a state map, `:data nil` and `:message-count 0` per handle.
  Count delivered frames on that handle only. Reconnects retain the count and data.
  Check terminal `"unauthorized"` before stale data. Use `:message-count` for
  nullable frames.
- **Shared endpoint state** from `get-data-reaction` or the optional `(http/init)`
  mirror at `[:_http-api :data api ep]` can expose an earlier user's HTTP response
  even after failure. SSE shared state follows the newest open handle and becomes
  nil when none remain. Prefer passing the owner's value to children. Never gate
  mounting the owner on an empty shared value.

### Respect the server contract

- Use `:method :sse` only for a GET returning 200 with `text/event-stream`. Check
  the named events. `:events` replaces `["changed"]`. Unnamed events and `"message"`
  always arrive. `"reconnect"` is reserved. Data is parsed JSON or the raw string.
  `:on-open` takes no args and runs on every open. `:on-message` receives parsed
  data. `:on-error` receives a string.
- Each frame replaces `:data`. For snapshot feeds render it directly. Confirm a
  snapshot on every connect or replay via `Last-Event-ID` for missed updates.
  A command updates only its own endpoint. Rely on a stream for changes when
  the server publishes them. For HTTP-only reads, refresh explicitly as needed.
- Let the client reconnect. Backoff doubles from 1 s to 30 s with `retry:` as a
  floor. A `reconnect` event reopens without an error, refreshing first only for
  `{"reason":"token-stale"}`.
- Configure `http/set-auth-token-provider!` once with a zero-arg token getter.
  HTTP retries and SSE reopens read it again. Explicit `:authorization` wins over
  the default Bearer header. For custom headers use `http/set-auth-token-injector!`
  with `(fn [request token] …)`. Passing nil restores the default.
- For a parsed 401 `{:reason "token-stale"}`, register `http/set-token-stale-handler!`
  with a zero-arg refresh function. Return a core.async read port that delivers
  or closes even on failure. A promise is treated as already complete. Avoid
  throws and recursive stale refreshes. Concurrent callers wait on one refresh.
  HTTP retries once. SSE can reopen repeatedly, even without a handler.
- Other 401s call `http/set-unauthorized-handler!`'s one-argument callback with
  the failed result, including on login. HTTP still delivers the failure. SSE
  ends and leaves shared state. Text responses cannot expose a structured reason.

## Forms

Read `docs/form.md` for field configuration, validation and nested examples.

1. Create `(form/create-form :id)` once per owner. Pass `{:initial-values m}`
   as the second argument for a map or dereferenceable source. Reusing the ID
   replaces the global `form/get-form` entry without updating existing references.
2. In render use `[:input (fields/register-field f :email {:validators [required]})]`.
   Validators take the raw value and return nil or an error string. First non-nil
   wins. Focus touches, change reads `event.target.value`, blur validates. Override
   `:on-change` for direct values with `#(fields/change-field-value f :date %)`
   or read `target.checked` for checkboxes.
3. Pass the form first to `fields/*`. Use `get-field-display-error` after touch,
   `get-form-display-error` for submission errors and `get-is-submitting` to
   disable submit. Getters return values. Read them in the component that displays
   them. `get-form-values` reads raw values. First touch copies the first truthy
   current, initial or default value. Beware `false` falling through.
4. Use `fields/validate-all-fields` to touch all fields and get the first error
   or nil. Use `fields/deregister-fields` to exclude hidden fields from validation
   and submission.

### Submit exactly once

The macro takes exactly three bindings. It prevents default, touches and validates
all fields, and skips the body on errors or an in-flight submission. Call its local
`dispatch` exactly once **before returning**, including every conditional branch.

```clojure
(defn submit-request [api ep opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http/raw-execute api ep opts)
               (fn [{:keys [success? data]}]
                 (resolve (when-not success?
                            (or (get-in data [:response :message])
                                "Request failed."))))))))

(defn rename-handler [f id]
  (form/create-form-submission f [_ {:keys [name]} dispatch]
    (dispatch (submit-request :projects :rename
                {:path-params {:id id} :params {:name name}}))))
```

- Pass nil for success, a string for failure or a promise resolving to either.
  Keep a fallback for network failures and null messages. Dispatch the promise
  itself. A later callback is too late to call `dispatch`.
- Missing, duplicate or invalid outcomes, exceptions and rejected promises mark
  failure and throw or reject. Keep `[:success]` and `[:failed msg]` for the
  lower-level `fields/handle-submit` callback that returns a result or read port.

### Nest fields

`form/FieldGroup` and `form/FieldArray` take `{:form parent :name k}` and a child
function. The parent can be a form or its registry keyword. Register inputs on
the child forms. Nested validation blocks parent submission.

- Group child args are `[nested-form]`. The parent field holds a map.
- Array child args are `[add! remove-at! rows]`. The parent field holds a vector
  of maps. `(add! m)` writes touched values. `(add!)` appends an empty form.
- Rows grow to match initial entries. With `:element-removal-strategy :both`
  (default), only call `(remove-at! i)`. With `:element-only`, also remove entry
  `i` from the reactive source synchronously in the same handler.

## Router

Read `docs/router.md` for mounting, ordered patterns and route diagnostics.

```clojure
(defn project-page []
  (let [id (:id @router/atom-params)]
    ^{:key id} [project-live id]))

(def routes
  ["" {["/projects/" :id] [:projects/detail project-page]}])
```

- Register each table via `(router/register-routes routes)` before calling
  `(router/start! {:default-component fallback})` once in the browser. Mount
  `[views/matched-route-panel]` in the root. Page components receive no args.
- Use `[pattern matched]`. A matched value is a map, ordered vector of route
  pairs or `[handler-keyword component]` leaf. Put literals before overlapping
  captures. First matching table wins. Duplicate names throw in development
  and log then replace the component in production. Reload after editing tables.
- Read `@router/atom-matched-route`, `@router/atom-params` and
  `@router/atom-query-params`. Use `(router/url-for :projects/detail :id 42
  {:query {:tab "logs"}})` for links. `navigate!` takes one keyword or path.
  Call it from handlers or lifecycle callbacks, never during render.
- Test with `(router/match-path "/projects/42?tab=logs")`. Expect
  `{:handler :projects/detail :route-params {:id "42"} :query-params {:tab "logs"}}`,
  empty maps for absent params and nil on no match. `[long :id]` captures a number.
  Use unique test routes and register once. The global registry has no public
  reset. Use `router/registration-report` to check names and `match-path` to
  detect overlapping patterns.

## Check the change

- For migrations, replace channel takes on pre-0.3 `execute` with `raw-execute`
  and removed `form/make-api` calls with form-first `fields/*` functions. In
  0.9.0 remove old shared-stream workarounds and cross-stream count comparisons.
- Exercise the cases affected by the edit. For forms check invalid input and
  failed submits. For reads switch IDs before a response arrives. For streams
  check first frame, reconnect, unauthorized state and cleanup. For routing
  round-trip `url-for` through `match-path`.
- Use the consuming project's build. In the toolkit checkout run the test and
  `lib-check` commands in `README.md`. The Node tests cover pure logic and the
  browser build checks public namespaces. Avoid importing transport internals.
