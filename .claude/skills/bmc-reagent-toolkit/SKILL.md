---
name: bmc-reagent-toolkit
description: Use when writing ClojureScript code against the reagent-toolkit libraries — bangmod.form (forms/validation), bangmod.http-api (declarative HTTP + SSE), bangmod.router (bidi/pushy routing for re-frame SPAs). Covers the exact APIs (0.9.0), the route-table grammar, `execute` (then deref) vs `raw-execute`, the `create-form-submission` submit contract, the SSE server contract, and sharp edges.
---

# reagent-toolkit (bangmod.form / bangmod.http-api / bangmod.router)

Three independent ClojureScript libraries for Reagent/re-frame apps. This skill targets
**0.9.0**. Docs live in `docs/{form,http-api,router}.md` of
https://github.com/bangmodcloud/reagent-toolkit — trust this skill for signatures; read the
source under `modules/*/src/bangmod/` only when something here doesn't cover it.

```clojure
{:deps {io.github.bangmodcloud/reagent-form     {:mvn/version "0.9.0"}
        io.github.bangmodcloud/reagent-http-api {:mvn/version "0.9.0"}
        io.github.bangmodcloud/reagent-router   {:mvn/version "0.9.0"}}}
```

They do not depend on each other — add only what the task needs.

> **The concept, in one paragraph.** `http-api` is declarative: a component `execute`s an
> endpoint in `r/with-let` and renders `(:data @x)`, the same for an HTTP request and an `:sse`
> stream, and never copies it into another atom; a command is a `bangmod.form` submission whose
> body fires the request and reports the outcome to `dispatch`. `raw-execute` returns one
> request's result on a channel — an app needs it in exactly one place, the fn that turns it into
> the promise a submission body dispatches. An "event layer" that `go`es, `raw-execute`s and
> dispatches is the imperative shape this library exists to replace; data that must change after
> a command is a stream, not a re-read.
>
> **Coming from 0.2.0** (what 0.3.0 / 0.4.0 changed in an app): `(a/<! (http-api/execute ...))`
> → `(a/<! (http-api/raw-execute ...))` everywhere a `go` block wants the one result;
> `execute` now fires and returns the endpoint's *reaction* (and opens the stream on an `:sse`
> endpoint). `form/make-api` is gone — call `bangmod.form.api` fns with the form first
> (`(partial fapi/register-field form)` where a bound fn read better), and build the submit
> handler with the `form/create-form-submission` macro. Nothing in `router` changed.
>
> **Coming from 0.6.0** (what 0.7.0 / 0.8.0 changed in an app): an endpoint's stored slot is
> now **"latest request wins"** (0.7.0) — an answer to a request a later one superseded is
> never written into it, so a screen switching from one id to another no longer shows the
> first id's late answer; code that read two concurrent, differently-parameterised calls off
> the one slot must read each off its own `raw-execute` channel. And `router/match-path`
> (0.8.0) is the public way to ask which route a path opens — a route-table test uses it, never
> `bangmod.router.internal`. `form` did not change.
>
> **Coming from 0.8.0** (what 0.9.0 changed in an app): each SSE stream has its own state, so
> `(:data @x)` is nil until that stream's first frame and never another id's or user's. Delete
> whatever worked around the shared slot: an `r/atom` filled from `:on-message`, or a
> `:message-count` noted at open and compared later. A count noted from one stream and compared
> with a later one now breaks, because each stream counts from 0. A loading check on the handle
> itself, `(nil? @x)`, must become one on `(:data @x)`: the handle is never nil. And
> `get-data-reaction` on an `:sse` endpoint is nil once every stream on it is closed. For a request,
> what `execute` returns now starts nil too, never at an earlier answer: delete code that noted the
> old value at mount to tell it from the new one. `router` and `form` did not change.

## bangmod.router

```clojure
(ns myapp.core
  (:require [bangmod.router.core :as router]
            [bangmod.router.views :as router-views]))
```

Boot order is the one rule: every feature calls `register-routes` first, then the app calls
`start!` exactly once.

- `(router/register-routes routes)` — merges one route table; each feature calls it in its
  own `init`.
- `(router/start! {:default-component fallback})` — installs the fallback for unmatched
  URLs, wires re-frame (`[:_router ...]` in app-db), starts history. Once, at boot, last.
- `[router-views/matched-route-panel]` — put once in the root view; renders whichever
  component matches the current URL.
- `(router/navigate! :account)` or `(router/navigate! "/settings/profile")` — from a
  lifecycle callback or event handler, NEVER from a render function (it can unmount the
  component mid-render).
- `(router/url-for :project-detail :id 42)` → `"/projects/42"`; append
  `{:query {:tab "logs"}}` as a final map arg for a query string.
- `(router/match-path "/projects/42?tab=logs")` (0.8.0) →
  `{:handler :project-detail :route-params {:id "42"} :query-params {:tab "logs"}}` — always
  those three keys, both param maps `{}` when empty — or `nil` when no table matches.
  `:query-params` values are always strings. A `:route-params` value has the type its bidi
  pattern gives it: a plain `:id` is a string, while with `["/orders/" [long :id]]` the path
  `"/orders/42"` gives `{:id 42}`, a number (and `"/orders/abc"` does not match).
  It is the same match navigation makes (first-registered wins, as on screen),
  needs only `register-routes` (no `start!`, no `js/window`) and changes no state. It is how a
  route table is tested: "this URL opens that screen, with these params".
- `@router/atom-params`, `@router/atom-query-params`, `@router/atom-matched-route` —
  reagent reactions over the current route.
- `(router/registration-report)` — dev check; returns `{:routed :registered :duplicates
  :orphan-routes :orphan-registrations}`.

### Route grammar

bidi tables where each **leaf is `[handler-keyword component]`** (not bidi's bare keyword).
Map tables and vector-of-pairs tables both work; path-param patterns go in the pattern
position:

```clojure
(def routes
  ["" {"/" [:home home-view]
       ["/projects/" :id] [:project-detail project-view]   ; :id lands in atom-params
       "/settings" {"/profile" [:settings-profile profile-view]}}])
```

Malformed tables (leaf without component, route that isn't a `[pattern matched]` pair)
throw at `register-routes` time.

### Sharp edges

- Registering the same handler keyword twice: throws in dev (`goog.DEBUG`), only
  `console.error` in production (the later component silently wins).
- Two features claiming the same URL under different keywords is NOT detected —
  first-registered wins.
- A routed keyword with no component renders the default component silently; catch with
  `registration-report`.
- `start!` and `navigate!` need a browser (pushy against `js/window`); matching does not.
  pushy's history is built only when `js/window` exists, so `bangmod.router.core` loads under
  a node test build that can load reagent, and `register-routes`, `match-path` and
  `registration-report` work there — never call `start!` in one.
- The route registry is global and has no public reset: a test registers keywords no feature
  uses (`:registry-test/...`) and asserts on those. It never `reset!`s the atoms in
  `bangmod.router.db` or `bangmod.router.internal`, and never calls `internal/parse` —
  `match-path` replaced every reason to.
- The documented surface is `bangmod.router.core` and `bangmod.router.views`, nothing else.
  `bangmod.router.table` (compiling) and `bangmod.router.match` (matching, 0.8.0) are the pure
  halves, loadable anywhere; `match-path` is the call a project makes, not `match`'s fns.

## bangmod.http-api

```clojure
(ns myapp.api.account
  (:require [bangmod.http-api.core :refer [defapi]]
            [myapp.config :as config]))

(defapi :account
  {:base-url config/API_BASE_URL}
  {:get             {:method :get  :uri "/api/account" :response-format :json}
   :changes         {:method :sse  :uri "/api/account"}            ; same URI as :get, live
   :history-changes {:method :sse  :uri "/api/account/history"}
   :auto-renew      {:method :post :uri "/api/commands/account/set-auto-renew"
                     :request-format :json :response-format :json}})
```

The app's entry ns must require this one: `execute` throws "Endpoint not found" for an API whose
`defapi` has not run. Endpoint spec keys:

- `:method` — `:get` (default) `:post :put :patch :delete :sse`. `:uri` — `:param` placeholders are
  filled from `:path-params`, percent-encoded.
- `:request-format` — `:json :url :transit :raw`. Required for every method but `:get`, even a
  `:delete` without params, unless the call passes `:body`; without it the call throws.
- `:response-format` — `:json` (default) `:text :transit :raw`. With `:json`, a `200` with an empty
  body counts as a FAILURE (it does not parse): the server answers `204`, or declare `:text`.
- `:timeout` (ms, default 10000), `:with-credentials`. `:_options` is reserved, never an endpoint.

### Rendering: `execute`, then deref

```clojure
(ns myapp.feature.account.view
  (:require [bangmod.http-api.core :as http-api]
            [reagent.core :as r]))

(defn account-page []
  (r/with-let [account        (http-api/execute :account :get)               ; HTTP GET
               account-stream (http-api/execute :account :history-changes)]  ; SSE
    [:div
     [:h1 (:name (:data @account))]
     [:p "Entries: " (count (:entries (:data @account-stream)))]]
    (finally (http-api/unsubscribe! account)                                 ; no-op: a request
             (http-api/unsubscribe! account-stream))))                       ; closes the stream
```

`execute` fires the request, or opens the stream, and returns something to deref. `(:data @x)` is
the latest body, or the stream's latest *frame* (one SSE message, its data parsed as JSON), and
the component re-renders when it changes. That is all a screen needs:

- **Use `@x` directly.** Never copy the data into an `r/atom` or app-db, and never fill one from
  `:on-message`. The library already holds it, reactively.
- **Only in a `with-let` binding,** which runs once per mount. In a plain render body it would
  fire again on every render.
- **`unsubscribe!` whatever `execute` returned** in the `finally`.
- **What the screen keeps watching is an `:sse` endpoint, one per read.** A `:get` is for what it
  reads once. After a command, do not `execute` the `:get` again: the stream delivers the change.
- **A frame carries everything its screen shows.** `:data` is the latest frame only, so for a list
  that grows the server sends the list, not the new entry. Do not collect frames client-side.

What `@x` holds:

| | Request | `:sse` stream |
|---|---|---|
| nothing yet | `nil` | `{:sse? true :connected? false :data nil :message-count 0 :error nil}` |
| received | `{:success? true :data <body>}` | `:connected? true`, `:data <latest frame>`, `:message-count n` |
| failed | `:success? false`, `:error <cljs-ajax error map>`, last good `:data` kept | `:connected? false`, `:error "<message>"`, last `:data` kept |

Check it in this order. Without the error branch a failed load says "Loading..." for ever:

```clojure
(let [{:keys [data error connected?]} @live]        ; an :sse endpoint
  (cond
    (= "unauthorized" error) [:div "Your session has ended."]   ; before data: it will not reconnect
    data                     [:div (:name data) (when-not connected? [:span "reconnecting…"])]
    error                    [:div "Could not load the account: " error]
    :else                    [:div "Loading..."]))
```

A stream reconnects by itself, except after `:error "unauthorized"`, which keeps the last `:data`. A
request is not sent again: a Retry button `execute`s the endpoint once more, and `@x` follows. A
request's `:error` is a map: show `(get-in error [:response :message])`, with a fallback text.

**Different ids, different users:**

- **A component for one id gets a `:key`**: `^{:key id} [project-live id]`, with
  `(http-api/execute :project :changes {:path-params {:id id}})` in its `with-let`. A new id is a
  new mount, so a new stream. Key by user id if the component stays mounted across a login.
- **Both start empty (0.9.0).** `@x` never shows what the endpoint held before this `execute`: not
  another id's data, not the previous user's, also when this request fails.
- **A stream's state is its own.** Only its own frames reach it, so two ids on one endpoint never
  mix.
- **A request's `@x` also follows later requests to the endpoint,** sent from anywhere with any
  opts; the latest one wins (0.7.0). Retry, refresh and a search box that `execute`s each new query
  rely on it. So one `:get` cannot show two ids side by side: use an `:sse` endpoint there.

**Who owns a stream:** a component, also for one that lasts as long as the login: `execute` it in
the signed-in shell, keyed by user id. Other components get the value as an argument. Where that
is impractical they read the endpoint's *slot*, `@(http-api/get-data-reaction :account :changes)`,
which shows the newest stream still open and is nil when none is. Opening a second stream on the
endpoint blanks it until that one's first frame, so keep one, in a component that stays mounted.
(A request endpoint's slot holds the last answer whoever asked for it, the previous user's included.)

**Suspense:** a stream opens during the first render and closes on unmount, so a render that React
throws away before mounting leaves it open. Give a part that can suspend a `Suspense` boundary of
its own, inside the component that opens the stream, never around both.

### One result as a value: `raw-execute`

`(http-api/raw-execute api ep {:path-params {:id 7} :params {...} :headers {...}})` fires the
request and returns a core.async channel delivering ONE map: `{:success? true :data <parsed
body>}` or `{:success? false :data <cljs-ajax error map>}` (`:status`, `:response`, ...). It is
always this request's own result, even when a later request superseded it for the slot. Its home
in an app is `submit-request`, the one fn that turns it into the promise a submission body
dispatches (see *Submitting*). To render an endpoint, use `execute`.

**`(a/<! (http-api/execute ...))` is a bug.** `execute` returns a reaction or a stream handle, not
a channel: the request goes out, then the take throws inside the `go` block and nothing after it
runs. Take only from `raw-execute`.

### The other functions

- `(http-api/unsubscribe! handle)` — closes the stream and cancels any pending reconnect. A no-op
  on a request's reaction, on nil and on a closed handle.
- `(http-api/subscribe api ep opts)` — what `execute` calls for an `:sse` endpoint; same options,
  same handle. Use the name only when no component can own the stream. Throws on an endpoint that
  is not `:sse`.
- Stream options, for `execute` and `subscribe`: `:path-params`, `:params` (query), `:events`
  (the named SSE event types treated as frames, default `["changed"]`, replaced by what you
  pass; unnamed frames always arrive), and callbacks for doing something *besides* rendering:
  `:on-message (fn [data])`, e.g. to settle a command waiting for its outcome; `:on-error
  (fn [msg])`; `:on-open (fn [])`, on EVERY (re)connection. Do not load data in `:on-open`.
- `(http-api/get-data-reaction api ep)` — the endpoint's slot as a reaction, without firing
  anything. Throws if the endpoint was never declared.
- `:body` in a request's opts (0.5.0) — a prebuilt body sent as-is, for a `js/FormData` multipart
  upload: `{:body (doto (js/FormData.) (.append "file" f))}`. It wins over `:params` and
  `:request-format`: no format is applied and no Content-Type is set, so the browser writes the
  multipart boundary. Declare the endpoint with `:response-format` only.
- `(http-api/init)` — optional; mirrors every slot into re-frame app-db at
  `[:_http-api :data api ep]`.

Auth, each registered once at boot:

- `(http-api/set-auth-token-provider! (fn [] @auth/access-token))` — `Authorization: Bearer
  <token>` on every request that has no `:authorization` header of its own, and on every stream
  (0.6.0), re-read on each (re)open. The server authenticates a stream route like any other, from
  that header and not the URL; cross-origin its CORS policy must allow `Authorization` and
  `Last-Event-ID`.
- `(http-api/set-auth-token-injector! (fn [request token] request'))` — puts the token somewhere
  else, e.g. `(assoc-in request [:headers :x-api-key] token)`. Gets the finished request map
  (`:uri :method :params :headers`; a stream's also goes through it), only when there is a token.
  `nil` restores the default, `bangmod.http-api.auth/bearer-injector`.
- `(http-api/set-token-stale-handler! f)` — for a 401 whose body is `{"reason": "token-stale"}`.
  `f` returns a channel that **delivers one value, or closes,** once a fresh token is in hand, and
  also when the reload failed: every stale request waits for it. Anything else it returns, a JS
  promise included, counts as done at once. The request is then retried ONCE; concurrent ones
  share the reload. Register it if the server sends `token-stale`: without it a stream re-opens
  with the refused token for ever, showing no `:error`. A request endpoint needs `:json` for this;
  on `:text` / `:raw` the same 401 counts as the session being over.
- `(http-api/set-unauthorized-handler! (fn [result] ...))` (0.5.0) — for every other 401: the
  session is over. Forget the token and go to login here, in ONE place; the caller still gets the
  result. It runs for a login request answered 401 too. A stream refused this way calls it once,
  has `:error "unauthorized"`, and is **not** re-opened.

### How reconnect actually works

The module owns reconnection; a screen never implements it. While it reconnects, `@x` keeps its
last `:data`.

- **On open**, per `sse/response-action`: 200 + `text/event-stream` connects; 401 `token-stale`
  reloads the token, then re-opens; **any other 401 ends the stream**; anything else (another
  status, a network error, the body ending) sets `:connected? false` and `:error` to `"HTTP
  <status>"` or `"connection lost"`, and re-opens on a backoff, 1 s doubling to 30 s. A server
  `retry:` raises every later delay, never lowers it.
- **A `reconnect` event means the server closed on purpose** (its deadline, load shedding). Its
  data is `{"reason": "..."}`. Reason `"token-stale"` reloads the token first, because re-opening
  with the same refused token would loop; every other reason just re-opens on the backoff. It is
  not an error: `@x` does not change and `:on-error` is not called.
- **What a new connection delivers is the server's contract.** A **snapshot stream** sends the
  current state as the first frame of *every* connection, so whatever was missed is replaced and
  the screen is current again by itself. To leave no gap, the server must start listening for
  changes before it reads the state it sends. The module neither asks for a snapshot nor checks:
  if the server only sends changes as they happen, the ones in the gap are lost, unless it
  replays them from `Last-Event-ID` (sent on a re-open once the server has sent an `id:`).

### Sharp edges

- `raw-execute` on an `:sse` endpoint throws — a stream has no single result — as does
  `subscribe` on a non-`:sse` one. `execute` accepts both (0.3.0+).
- Two concurrent requests to one endpoint with different params cannot both be rendered, from `@x`
  or from the slot; read each off its own `raw-execute` channel.
- The registries — forms, api-specs, route tables — are `defonce`, so they survive a
  shadow-cljs hot reload (0.2.0+). Re-evaluating a `defapi` overwrites the endpoints it names,
  but one you deleted stays until a full reload. Re-running `register-routes` with a keyword
  already registered throws in dev, so an edited route table needs a full reload.
- `:headers {:authorization ...}` on a call replaces the auto-injected token for that call.
- A project requires `bangmod.http-api.core`. To pin its server's contract in a node test it may
  also call these, from `bangmod.http-api.sse` and `bangmod.http-api.retry`, which load without a
  browser:

  | Call | Answers |
  |---|---|
  | `(sse/stream-url base-url uri path-params params)` | the URL a stream opens against — path and query params joined, never a credential |
  | `(sse/response-action status content-type reason)` | `:open` / `:reload-token` (401 `token-stale`) / `:session-over` (any other 401) / `:backoff` |
  | `(retry/token-stale-401? result)` | is this `raw-execute` result the server's `token-stale` 401 (reads `[:data :response :reason]`) |
  | `(retry/session-over-401? result)` | is this failed result a 401 a token reload cannot fix (any 401 that is not `token-stale`) |
  | `(retry/reload-before-reopen? reason)` | must the token be reloaded before re-opening after this `reconnect` reason — true only for `token-stale` |
  | `retry/stale-token-reason` | the string `"token-stale"`, shared by the 401 body and the `reconnect` frame |

  Everything else in those two namespaces, and all of `bangmod.http-api.internal` and
  `bangmod.http-api.request`, is the module's own.

## bangmod.form

```clojure
(ns myapp.views.login
  (:require [bangmod.form.api  :as fapi]     ; everything you do WITH a form — form is arg 1
            [bangmod.form.core :as form]))   ; create-form, get-form, create-form-submission, FieldArray/FieldGroup
```

Create outside render; the form is registered globally under its id:

- `(form/create-form :login)` / `(form/create-form :login {:initial-values {...}})` —
  `:initial-values` is a map or anything derefable holding one. Re-creating with the same id
  silently replaces the registry entry (`form/get-form` follows the newest).
- `(form/get-form :login)` — the registered form from anywhere; throws if there is none.
- `(form/create-form-submission form [form values dispatch] body...)` — **macro**, builds the
  `:on-submit` handler. See *Submitting*.
- `(form/create-success-submission-result)` / `(form/create-failed-submission-result msg)` —
  only for the lower-level `fapi/handle-submit` path; not used with `create-form-submission`.

**Every operation on a form is a `bangmod.form.api` fn with the form as first argument**:
`register-field deregister-fields get-field-display-value get-field-display-error
get-raw-field-value change-field-value validate-field touch get-all-fields-errors
get-form-values validate-all-fields get-initial-values get-is-submitting
get-form-display-error` (+ the lower-level `handle-submit` / `start-submission` /
`handle-form-submission-result`). Getters return VALUES (not reactions) and register the
reactive dependency when read inside a render — call them where you use them. `form/make-api`
(0.2.0's map of pre-bound fns) is **removed**; where a render body registers many fields,
`(partial fapi/register-field form)` in a `let` keeps it readable.

### Fields

```clojure
[:input.input (fapi/register-field login-form :email
                {:id "login-email" :type "email"
                 :validators [v/required]
                 :class (when (fapi/get-field-display-error login-form :email) "input-error")})]
(when-let [err (fapi/get-field-display-error login-form :email)] [:p.error-text err])
```

`register-field` returns the complete controlled-input props (`:value :on-change :on-blur
:on-focus :id :type` + passthrough of extra keys like `:class`). Config: `:validators`
(vector of `(fn [value]) -> error-string-or-nil`, first error wins), `:default-value`,
`:id` (defaults to field-name), `:type` (default `"text"`), `:placeholder` (NO default),
and `:on-change`/`:on-blur`/`:on-focus` overrides.

The generated `:on-change` reads `(.. e -target -value)` — for custom controls (date
pickers, selects) that pass a raw value, override it:
`:on-change #(fapi/change-field-value form :start-date %)`. Extra keys in the config flow
through to the element, so a control's own props ride along. react-datepicker
(`["react-datepicker" :default DatePicker]`):
`[:> DatePicker (fapi/register-field form :d {:date-format "dd/MM/yyyy" :selected
(fapi/get-field-display-value form :d) :on-change #(fapi/change-field-value form :d %)})]`
— the form then holds a `js/Date` (initial values must be `js/Date` too; stringify in the
submission body); the `:value` also passed is a Date, which react-datepicker ignores.

### Submitting

```clojure
;; Once, in an app-level ns — the app's one `raw-execute` (a = clojure.core.async):
(defn submit-request
  "Fires the request. A promise of nil on success, of an error message on failure."
  [api endpoint opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http-api/raw-execute api endpoint opts)
               (fn [{:keys [success? data]}]
                 (resolve (when-not success?
                            (or (get-in data [:response :message]) "Request failed"))))))))

;; In the view:
(let [login-form (form/create-form :login)
      on-submit  (form/create-form-submission login-form [_ {:keys [email password]} dispatch]
                   (dispatch (submit-request :auth :login {:params {:email email :password password}})))]
  (fn [] [:form {:on-submit on-submit} ...
          (when-let [err (fapi/get-form-display-error login-form)] [:p.error-text err])]))
```

Mapping a request to `nil`-or-message is the whole integration. Keep the fallback message: a
network failure or timeout has no `:response`, and a bare `nil` would report success.

`create-form-submission` reads like a `fn` with the form in front; the binding vector is
exactly `[form values dispatch]` (each may destructure). On submit it prevents default and
touches + validates every field; if any field errors (errors are now visible) or a submission
is in flight, the body is NOT run. Otherwise the body runs once and must call **`dispatch`
exactly once** with:
- `nil` → success
- a string → failure; becomes `get-form-display-error`
- a promise resolving to either → the form stays submitting until it settles

Everything else — another value (incl. a `[:success]` vector), a second call, never calling
it, a rejected promise, a promise resolving to a non-outcome, a throwing body — marks the form
failed with the error's message **and throws**, so the form never sticks in submitting and the
mistake is loud. Every path through the body must end in one `dispatch`.

A body whose outcome is reported elsewhere just dispatches `nil`: the form's part is done once
the request is handed over.

The lower-level `(fapi/handle-submit form on-submit-fn)` still exists — `on-submit-fn` gets
the values and returns `create-success-submission-result` / `create-failed-submission-result`
(directly or via a core.async read port) — don't use it in new code. Both paths share
`fapi/start-submission` (the touch-all / refuse-while-submitting gate; returns the values map
or nil) and `handle-form-submission-result`, so their state transitions are identical.
`get-form-display-error` is `nil` while submitting; field errors are `nil` until touched.

### Reading a form outside submit

- `(fapi/get-form-values form)` — all raw values as a map, any time. A never-touched field
  reads `nil`, not its initial value (`touch` copies the initial value in; a submit touches
  everything).
- `(fapi/validate-all-fields form)` — touch + validate everything, return first error or nil
  (wizard-step checks).
- `(fapi/get-initial-values form)`.

### Nested forms

```clojure
[form/FieldGroup {:form parent :name :billing-address}
 (fn [nested-form] ...(fapi/register-field nested-form :street {...}) etc...)]

[form/FieldArray {:form parent :name :items}          ; also :element-removal-strategy :both|:element-only
 (fn [add-fn remove-fn item-forms]
   ;; item-forms: vector of sub-forms; (add-fn) or (add-fn {:qty 1}); (remove-fn idx)
   ...)]
```

`:form` may be the form value or its registry keyword. On the parent the array is ONE
field: its value is a vector of row maps, and the first row error becomes the field's error
(blocks submit). `add-fn`'s map is applied as touched values (validators run at once), not
as initial values.

FieldArray rows follow the parent's `:initial-values` for `:name` (a vector of row maps):
every render ensures at least one row per entry, so a reactive `:initial-values` grows the
array live. `:element-removal-strategy` decides what `(remove-fn idx)` means:
- `:both` (default) — array owns removal: drops the sub-form AND hides that initial-values
  entry, so the remaining rows keep their entries and nothing is re-added. Use with a plain
  `:initial-values` you never shrink yourself.
- `:element-only` — YOUR code owns removal: drops the sub-form only; you must remove the
  entry from the reactive `:initial-values` source in the SAME handler, synchronously
  (`(remove-fn idx) (swap! items remove-nth idx)`), or the "one row per entry" rule puts the
  row back / shifts later rows.
Never do both (shrink the source under `:both` → the next row goes blank); never do
neither (`:element-only` without shrinking → row comes back).

### Performance model (why big forms stay fast)

Each field gets its own reactions; a keystroke re-renders only components reading THAT
field. FieldArray/FieldGroup register their aggregate value on the parent as a reaction
ONCE — edits inside a row never write parent state. The granularity is your component
boundaries: split big forms into per-section components so only the edited section
re-renders.
