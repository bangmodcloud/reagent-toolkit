---
name: bmc-reagent-toolkit
description: Use when writing ClojureScript code against the reagent-toolkit libraries — bangmod.form (forms/validation), bangmod.http-api (declarative HTTP + SSE), bangmod.router (bidi/pushy routing for re-frame SPAs). Covers the exact APIs (0.8.0), the route-table grammar, `execute` vs `raw-execute`, the `create-form-submission` submit contract, the SSE server contract, and sharp edges.
---

# reagent-toolkit (bangmod.form / bangmod.http-api / bangmod.router)

Three independent ClojureScript libraries for Reagent/re-frame apps. This skill targets
**0.8.0**. Docs live in `docs/{form,http-api,router}.md` of
https://github.com/bangmodcloud/reagent-toolkit — trust this skill for signatures; read the
source under `modules/*/src/bangmod/` only when something here doesn't cover it.

```clojure
{:deps {io.github.bangmodcloud/reagent-form     {:mvn/version "0.8.0"}
        io.github.bangmodcloud/reagent-http-api {:mvn/version "0.8.0"}
        io.github.bangmodcloud/reagent-router   {:mvn/version "0.8.0"}}}
```

They do not depend on each other — add only what the task needs.

> **The concept, in one paragraph.** `http-api` is declarative: a component `execute`s an
> endpoint and renders the reaction (or, on an `:sse` endpoint, the frames its own stream
> delivers); a command is a `bangmod.form` submission whose body fires the request and reports the
> outcome to `dispatch`. `raw-execute` is the channel-returning primitive those two are built
> on — an app needs it in exactly one place, the fn that turns it into the promise a
> submission body dispatches. An "event layer" that `go`es, `raw-execute`s and dispatches is
> the imperative shape this library exists to replace; data that must change after a command
> is a stream, not a re-read.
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
  (:require [bangmod.http-api.core :as http-api :refer [defapi]]))

(defapi :account
  {:base-url config/API_BASE_URL}
  {:get             {:method :get  :uri "/api/account" :response-format :json}
   :changes         {:method :sse  :uri "/api/account"}   ; same URI as :get
   :history-changes {:method :sse  :uri "/api/account/history"}
   :auto-renew      {:method :post :uri "/api/commands/account/set-auto-renew"
                     :request-format :json :response-format :json}})
```

Endpoint spec keys: `:method` (`:get :post :put :patch :delete :sse`), `:uri` (`:param`
placeholders, values percent-encoded), `:request-format` / `:response-format`
(`:json :url :transit :raw` / `:json :text :transit :raw`), `:timeout` (ms, default 10000),
`:with-credentials`. `:_options` is reserved — never an endpoint name.

- `(http-api/raw-execute :account :get)` / `(raw-execute api ep {:path-params {:id 7}
  :params {...} :headers {...}})` — fires the request and returns a core.async channel
  delivering ONE map: `{:success? true :data <parsed body>}` or `{:success? false :data
  <cljs-ajax error map>}` (failure `:data` has `:status`, `:response`, ...). The channel always
  gets THIS request's own result. Its home in an app is the one fn that turns it into the
  promise a submission body dispatches (see *Submitting*); a component that only renders an
  endpoint uses `execute`.
- `(http-api/execute api ep opts)` — fires `raw-execute` and returns the endpoint's
  **reaction** (`get-data-reaction`): nil until the first response, then the same
  `{:success? ... :data ...}` map, with `:error` merged in after a failure while the last good
  `:data` survives. It holds the answer to the **latest request sent** to the endpoint
  (0.7.0): an earlier request answering late never replaces it. For a component that loads on
  mount and renders whatever the endpoint holds:
  `(r/with-let [info (http-api/execute :api :myinfo)] [:div (:data @info)] (finally (http-api/unsubscribe! info)))`.
  Never call it inside a render fn — that re-fires / re-opens on every render.
  On an `:sse` endpoint `execute` is `subscribe`: it opens the stream and returns the handle,
  which derefs to `{:sse? true :connected? bool :data <latest frame> :message-count n :error
  msg-or-nil}`. That is the endpoint's shared slot, so its `:data` can be a previous stream's
  frame; render a stream from its own `:on-message` (see *The canonical SSE pattern*).
- **`(a/<! (http-api/execute ...))` is a bug.** `execute` returns a reaction (or a stream
  handle), and neither is a channel: the request goes out, then the take throws inside the `go`
  block and nothing after it runs. Deref what `execute` returns; take only from `raw-execute`.
- `(http-api/subscribe :account :changes {:path-params {...} :on-open #(...) :on-message
  (fn [data] ...) :on-error (fn [msg] ...) :events ["changed"]})` — SSE endpoints only;
  returns a handle (derefable as above). `:events` lists extra named SSE event types treated
  as messages (default `["changed"]`).
- `(http-api/unsubscribe! handle)` — ALWAYS call at unmount (a `with-let` `finally`). A no-op
  on a plain-request reaction or nil, so a `with-let` `finally` can close whatever `execute`
  returned.
- `(http-api/set-auth-token-provider! (fn [] @auth/access-token))` — once at boot; injects
  `Authorization: Bearer <token>` on every request without an explicit `:authorization`
  header. **SSE streams get the same header** (0.6.0), re-read from the provider on every
  (re)open — never a token in the URL, so the server authenticates a stream route from
  `Authorization` like any other route, and cross-origin its CORS policy must allow
  `Authorization` and `Last-Event-ID`. Before 0.6.0 the stream sent `?access_token=`; a server
  still reading only that refuses every stream.
- `(http-api/set-auth-token-injector! (fn [request token] request'))` — decides WHERE the
  provider's token goes: a fn over the finished cljs-ajax request map (`:uri :method :params
  :headers`), e.g. `(assoc-in request [:headers :x-api-key] token)` or `(assoc-in request
  [:params :api_key] token)`. Only called when the provider returned a token. The default,
  `bangmod.http-api.auth/bearer-injector`, is the behaviour above (explicit header wins);
  `nil` restores it. Streams go through it too (0.6.0) — their map is
  `{:uri :method :params :headers :with-credentials}`.
- `(http-api/set-token-stale-handler! f)` — `f` returns a channel (any core.async read port)
  that **delivers one value, or closes,** once a fresh token is in hand; the module takes once
  and ignores the value. A non-channel return counts as already done. A 401 whose body is
  `{:reason "token-stale"}` triggers ONE reload+retry, shared across concurrent requests.
- `(http-api/set-unauthorized-handler! (fn [result] ...))` (0.5.0) — once at boot, in the auth
  feature; called once for each 401 that is NOT `token-stale`: the session is over, not merely
  out of date (forget the token, navigate to login). It runs beside delivering the result to
  the caller, so a lapsed session is routed to login in ONE place and no loader does it itself.
  Streams too (0.6.0): a stream refused with such a 401 calls it once, sets
  `:error "unauthorized"`, and is **not** re-opened.
- `:body` in the runtime opts (0.5.0) — a prebuilt request body sent as-is, for a `js/FormData`
  multipart upload: `{:body (doto (js/FormData.) (.append "file" f))}`. It wins over `:params`
  and the endpoint's `:request-format`: no format is applied and no Content-Type is set, so the
  browser writes the multipart boundary. Declare the endpoint with `:response-format` only, and
  keep `:params` for JSON bodies.
- `(http-api/init)` — optional; mirrors all data into re-frame app-db at `[:_http-api :data]`.
- `@(http-api/get-data-reaction :account :get)` — the same reaction `execute` returns, without
  firing anything; throws if the endpoint was never declared.

### How reconnect actually works

The module owns reconnection; a screen never implements it. The mechanics, because a screen's
behaviour depends on them:

- **The transport is `fetch` reading the response body** (0.6.0; it was `EventSource`), so the
  module sees the open's status and decides per `sse/response-action`: 200 +
  `text/event-stream` reads the stream; 401 `{"reason":"token-stale"}` reloads the token, then
  re-opens; **any other 401 ends the stream** (unauthorized handler, `:on-error`
  `"unauthorized"`); anything else — another status, a network error, the body ending — calls
  `:on-error` with `"HTTP <status>"` or `"connection lost"` and re-opens on a backoff (1 s
  doubling, capped at 30 s), **re-reading the token from the provider at every open**. A server
  `retry:` raises the backoff's floor; it never makes a re-open faster.
- **A `reconnect` event means the server closed on purpose** — its own deadline, or load
  shedding. This is a server contract: its data is `{"reason": "..."}`.
- **The module re-opens the connection; what the new one delivers is up to the server.** A
  **snapshot stream** sends the current state as the first frame of *every* connection, so
  whatever was missed is replaced rather than replayed and the screen is current again by
  itself. That is a contract the server has to keep, and to leave no gap it must start listening
  for changes before it reads the state it sends. The module neither asks for a snapshot nor
  checks for one: on a server that only sends changes as they happen, events from the gap are
  lost and the screen stays stale, unless the server replays them from `Last-Event-ID` (sent on
  a re-open once the server has sent an `id:`).
- **`token-stale` is the one reason a plain re-open cannot recover from.** The new connection
  would read the same token and be refused again, in a loop, so the token is reloaded first.
  Every other reason (`token-expired`, `subscriber-dropped`, ...) re-opens on the backoff
  without a reload.
- **A scheduled re-open is not scheduled twice.** A terminal frame followed by an error leaves
  the one pending timer alone, so it never opens a second stream.

### The canonical SSE pattern

A stream is opened where the screen mounts and closed where it unmounts. Its `:on-message`
keeps the latest frame in an atom local to that mount, and the screen shows a loading state
until the first one arrives. Each read the screen keeps watching is its own stream. The pattern
assumes **snapshot streams**: the server sends the current state first on every connection (see
above), which is what lets the screen do without a plain read, on mount or on `:on-open`:

```clojure
(defn account-page []
  (r/with-let [account (r/atom nil)                                 ; each stream's own latest frame
               ledger  (r/atom nil)
               changes (http-api/execute :account :changes          ; :sse → opens the stream
                                         {:on-message #(reset! account %)})
               history (http-api/execute :account :history-changes  ; a second read, a second stream
                                         {:on-message #(reset! ledger %)})]
    [:div
     [:p "Balance: " (if-let [a @account] (:balance a) "Loading...")]
     [:p "Entries: " (if-let [l @ledger] (count (:entries l)) "Loading...")]]
    (finally (http-api/unsubscribe! changes)
             (http-api/unsubscribe! history))))
```

**Do not render `(:data @changes)` here.** The handle reads the endpoint's shared slot, which
`unsubscribe!` does not clear: after Alice logs out and Bob logs in, Bob's new handle derefs to
Alice's last frame until his own first frame arrives. The local atom starts empty on each mount
and only its own stream writes to it.

**A screen for an id, or one that stays mounted across a login, also needs a `:key`**:
`^{:key id} [project-live id]`, with `{:path-params {:id id} :on-message #(reset! frame %)}`
inside `project-live`. `with-let` opens once per mount, so only a remount gives the new id a new
stream and a new atom.

**Keep the frame local; do not copy it into app-db.** Pass it to child components as an
argument. `@(http-api/get-data-reaction :account :changes)` reads the shared slot from anywhere,
so use it only where a previous id's or user's frame cannot be there. `:on-message` may also
react to a frame, such as settling a command still waiting for its outcome.

`:on-open` fires on EVERY (re)connection, including the first; use it for connection status (a
"connected" indicator), not for loading — on a snapshot stream the first frame already carries
what a load would fetch.

### Sharp edges

- **The data slot (reaction / app-db) is "latest request wins"** (0.7.0). Each request is
  numbered per endpoint when it is sent, and only the latest one's answer is written: fire
  `:get` for id 1, then for id 2, and id 1 answering last does not put id 1 back on screen;
  while id 2 is in flight the slot keeps what it held before. A superseded request's
  `raw-execute` channel still gets its own result, so two concurrent calls to one endpoint with
  different params cannot both be read off the slot — read each off its own channel. The
  stale-token retry is the same request and keeps its number; SSE is unaffected. Before 0.7.0
  every answer was written as it arrived, and the late one won.
- The slot keeps the last successful `:data` across failures — a failed **latest** call sets
  `:success? false` and puts the failure under `:error` there; a superseded call that fails
  leaves the slot alone. The channel result is the raw failure either way.
- **`unsubscribe!` does not clear the slot.** A stream re-opened for another id, or another
  user, derefs to the previous one's last frame until its own first frame arrives. Render from
  an atom its own `:on-message` fills, as in the canonical pattern.
- **`:message-count` cannot tell two streams apart.** It counts the frames written to the
  endpoint's shared slot, whichever stream they came from. When a `:key` change remounts a
  component, the new stream opens before the old one's `finally` runs, so a waiting frame of the
  old id can still raise the count after the new component read it. Use it only to notice that a
  frame arrived when its value equals the last one.
- `raw-execute` on an `:sse` endpoint throws — a stream has no single result — as does
  `subscribe` on a non-`:sse` one. `execute` accepts both (0.3.0+).
- The registries — forms, api-specs, route tables — are `defonce`, so they survive a
  shadow-cljs hot reload (0.2.0+). Re-evaluating a `defapi` overwrites the endpoints it names,
  but one you deleted stays until a full reload. Re-running `register-routes` with a keyword
  already registered throws in dev, so an edited route table needs a full reload.
- Passing `:headers {:authorization ...}` replaces the auto-injected token for that call.
- Pure/testable halves: `bangmod.http-api.sse` and `bangmod.http-api.retry` load without a
  browser; `bangmod.http-api.internal` requires `ajax.core` (needs `js/XMLHttpRequest`) and is
  internal — never required from a project. What a project may call from the two pure halves,
  to pin its server's contract in a node test:

  | Call | Answers |
  |---|---|
  | `(sse/stream-url base-url uri path-params params)` | the URL a stream opens against — path and query params joined, never a credential |
  | `(sse/response-action status content-type reason)` | `:open` / `:reload-token` (401 `token-stale`) / `:session-over` (any other 401) / `:backoff` |
  | `(retry/token-stale-401? result)` | is this `raw-execute` result the server's `token-stale` 401 (reads `[:data :response :reason]`) — what triggers the token-stale handler |
  | `(retry/session-over-401? result)` | is this failed result a 401 a token reload cannot fix (any 401 that is not `token-stale`) — what triggers the unauthorized handler |
  | `(retry/reload-before-reopen? reason)` | must the token be reloaded before re-opening after this `reconnect` reason — true only for `token-stale` |
  | `retry/stale-token-reason` | the string `"token-stale"`, shared by the 401 body and the `reconnect` frame |

  Nothing else in either namespace is a project's to call; the parser, the backoff state and
  the handler setters are the module's own. The same holds for `bangmod.http-api.request`
  (0.7.0, `.cljc`): the request lifecycle — numbering, the stale-token retry, writing to the
  slot and the channel — split out so the library unit-tests it; it is not a project's to call.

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
;; Once, in an app-level ns — the app's one `raw-execute`:
(defn ch->promise [ch] (js/Promise. (fn [resolve _] (a/take! ch resolve))))

(defn submit-request
  "Fires the request; a promise of nil on success, of the error message on failure."
  [api endpoint opts]
  (-> (ch->promise (http-api/raw-execute api endpoint opts))
      (.then (fn [{:keys [success? data]}]
               (when-not success? (or (get-in data [:response :message]) "Request failed"))))))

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
