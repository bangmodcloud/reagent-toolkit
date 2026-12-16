# reagent-http-api

`io.github.bangmodcloud/reagent-http-api` — namespace `bangmod.http-api.*`

A declarative wrapper around [cljs-ajax](https://github.com/JulianBirch/cljs-ajax) for REST
calls, plus a live-update path (`:method :sse`) and optional re-frame integration. Describe
each API once as a map of endpoints; `execute`/`raw-execute`/`subscribe` handle the
request/stream, bearer token injection, and (for SSE) reconnects.

## Install

See the [root README](../README.md#installation) for `deps.edn` / git-dependency snippets.

## Quick start

Declare the API once:

```clojure
(ns myapp.api.account
  (:require [bangmod.http-api.core :refer [defapi]]))

(defapi :account
  {:base-url "https://api.example.com"}
  {:get             {:method :get :uri "/api/account/me" :response-format :json}
   :changes         {:method :sse :uri "/api/account/me"}            ; the same URI, live
   :history-changes {:method :sse :uri "/api/account/me/history"}})
```

Require this namespace from the app's entry point. `execute` throws "Endpoint not found" for an
API whose `defapi` has not run.

### In a reagent component

`execute` the endpoint in `r/with-let`, then deref what it returns. That is the whole pattern,
and it is the same for an HTTP request and a live stream:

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

The bindings run once, when the component mounts: one request goes out and one stream opens.
`(:data @x)` is the latest body, or the stream's latest frame (one SSE message, its data parsed
as JSON), and the component re-renders when it changes. There is nothing to copy into an atom or
into app-db. Do not call `execute` in a render body outside `r/with-let`: it would fire again on
every render.

`unsubscribe!` closes a stream and does nothing to a request, so the `finally` can take whatever
`execute` returned.

`:data` is the latest frame only; frames are not added up. Each frame must therefore carry
everything the screen shows. For a list that grows, have the server send the list, not the new
entry.

Besides `:data`, the map in `@x` says how things stand:

| | Request | `:sse` stream |
| --- | --- | --- |
| nothing received yet | `nil` | `{:sse? true :connected? false :data nil :message-count 0 :error nil}` |
| received | `{:success? true :data <parsed body>}` | `:connected? true`, `:data <latest frame>`, `:message-count n` |
| failed | `:success? false`, `:error <cljs-ajax error map>`; the last good `:data` stays | `:connected? false`, `:error <message>`; the last `:data` stays |

So loading, failure and connection status need no callback. Check them in this order:

```clojure
(defn account-live []
  (r/with-let [live (http-api/execute :account :changes)]
    (let [{:keys [data error connected?]} @live]
      (cond
        (= "unauthorized" error) [:div "Your session has ended."]
        data                     [:div (:name data)
                                  (when-not connected? [:span "reconnecting…"])]
        error                    [:div "Could not load the account: " error]
        :else                    [:div "Loading..."]))
    (finally (http-api/unsubscribe! live))))
```

- **`"unauthorized"` comes first.** It is the one error after which the library does not reconnect
  (see [Reconnecting](#reconnecting)), and the stream's last `:data` is still there: checked later,
  the screen would say "reconnecting…" for good. An app whose unauthorized handler goes to the
  login page hardly shows this branch.
- **Without the `error` branch** a load that fails says "Loading..." for as long as it keeps
  failing.
- **A stream's `:error` is a string. A request's is a map:** show
  `(get-in error [:response :message])` if your server sends one, with a text of your own for when
  there was no response at all.
- **A request is not sent again by itself.** A Retry button `execute`s the same endpoint once
  more: `@x` follows the endpoint's later requests.

### One component per id

`r/with-let` opens the stream once per mount. Give a component that shows one id a `:key`, so
that a new id is a new mount, with a stream of its own:

```clojure
(defapi :project {:base-url "https://api.example.com"}
  {:changes {:method :sse :uri "/api/projects/:id"}})

(defn project-live [id]
  (r/with-let [project (http-api/execute :project :changes {:path-params {:id id}})]
    (let [{:keys [data error]} @project]
      (cond
        data  [:h1 (:name data)]
        error [:div "Could not load the project: " error]
        :else [:div "Loading..."]))
    (finally (http-api/unsubscribe! project))))

(defn project-page [id]
  ^{:key id} [project-live id])
```

Every stream has its own state. The new id starts at "Loading...", never at the old id's data,
and two ids can be on screen at the same time. The same goes for a change of user: key by user
id if the component stays mounted across a login.

A request starts empty in the same way. `@x` is `nil` until this request has answered, and if it
fails there is an `:error` and no `:data`: what the endpoint answered before this call, for another
id or another user, never shows. The price is a "Loading..." each time the screen is opened again.

Later requests are another matter: `@x` follows them, whoever sends them and with whatever options.
Retry and refresh rely on that, and so does a search box that `execute`s again with each new query.
It also means that one request endpoint cannot show two ids side by side: both components would
show the latest answer. Use an `:sse` endpoint there.

### Auth

Attach a token to every request automatically, once at boot:

```clojure
(http-api/set-auth-token-provider! (fn [] @auth/access-token))
```

By default it goes out as `Authorization: Bearer <token>` (a call that sets its own
`:authorization` header keeps it). SSE streams are authenticated the same way — the same
header, re-read on every (re)open — so the server authenticates a stream route exactly like
any other route, and the token is not in the URL. Cross-origin, the server's CORS policy must
allow the `Authorization` request header, and `Last-Event-ID` once a stream sends ids. If your
API wants the token somewhere else, register an injector — a function over the finished request
map, called whenever the provider returned a token (streams go through it too):

```clojure
(http-api/set-auth-token-injector!
  (fn [request token] (assoc-in request [:headers :x-api-key] token)))
```

Two kinds of 401 get a hook, so the auth feature owns them and no loader has to:

```clojure
;; 401 {:reason "token-stale"} — reload the token, the request retries once on its own
(http-api/set-token-stale-handler! (fn [] (auth/reload-token!)))   ; returns a channel

;; any other 401 — the session is over: forget the token, go to login
(http-api/set-unauthorized-handler!
  (fn [_result]
    (reset! auth/access-token nil)
    (router/navigate! :login)))
```

The library only tells the two apart; what a lapsed session *means* stays in your handler.
After a session-over 401 the caller still receives the result, so its own error branch renders as
it would have. After a `token-stale` one it receives only the retry's result. Both hooks apply to
SSE streams too: a stream refused with `token-stale` reloads and re-opens, and a stream refused
with any other 401 calls the unauthorized handler once and stays closed (see
[Reconnecting](#reconnecting)).

Four things to get right:

- **The token-stale handler's channel must complete, also when the reload fails.** Every stale
  request waits for that one reload. A handler that throws, or a channel that never delivers or
  closes, leaves them all waiting, and so does a refresh request that is itself answered
  `token-stale`. A JS promise is not waited for: return a channel.
- **Register the token-stale handler if your server sends `token-stale`.** Without one, a
  request's 401 is delivered like any other failure, but a stream keeps re-opening with the same
  token on the backoff, with no `:error` and no `:on-error`.
- **A request recognises `token-stale` only in a parsed body**, so in the default
  `:response-format :json`. On a `:text` or `:raw` endpoint the same 401 counts as the session
  being over.
- **The unauthorized handler also runs for the login request.** If wrong credentials answer 401,
  the handler must be harmless there.

## API reference

`bangmod.http-api.core`:

| Function | Description |
| --- | --- |
| `(defapi api-name options endpoints-spec)` | Declares one named REST/SSE API. `options` is `{:base-url "..."}`. `endpoints-spec` is `endpoint-name -> spec` — see below. |
| `(execute api-name endpoint-name opts?)` | Request endpoint: fires it, returns a reaction that is `nil` until this request answers and follows the endpoint's later requests after that, `opts` as for `raw-execute`. `:sse` endpoint: opens the stream, returns the subscription handle, `opts` as for `subscribe`. Either way, deref it in a component: `(:data @x)` is the latest body/frame. |
| `(raw-execute api-name endpoint-name opts?)` | Fires one request, returns a channel with `{:success? bool :data ...}`. `opts`: `:path-params` (fills `:param` in the URI), `:params` (query/body), `:body` (a prebuilt body sent as-is — a `js/FormData` for multipart; wins over `:params` and `:request-format`), `:headers` (an `:authorization` here replaces the auto-injected token for that call). The channel always delivers this request's own result, even when a later request has superseded it for the slot. The reaction/re-frame slot holds the answer to the latest request sent to the endpoint, and keeps the last successful `:data` across failures — a failed latest call sets `:success? false` and puts the failure under `:error` there. |
| `(subscribe api-name endpoint-name opts?)` | Opens a live subscription against an `:sse` endpoint, returns a handle that derefs to this stream's own state, `{:sse? true :connected? bool :data <latest frame> :message-count n :error msg-or-nil}`. `opts`: `:path-params`, `:params` (query parameters), `:on-open` (0-arg, on every connection including the first), `:on-message` (1-arg, parsed frame data), `:on-error` (1-arg, message string), `:events` (the named SSE event types to deliver, default `["changed"]`; a list you pass replaces it, and unnamed frames always arrive). |
| `(unsubscribe! handle)` | Closes the connection, cancels any pending reconnect, and takes the stream out of the endpoint's slot. The handle keeps its last state. Safe on an already-closed handle; a no-op on anything that isn't a subscription (a plain-request reaction, `nil`), so a component can pass whatever `execute` returned. |
| `(set-auth-token-provider! f)` | Registers a 0-arg fn returning the access token (or `nil`); whenever it returns one, the injector puts it on the request. Read fresh on every attempt, so a retry after a token reload — or a stream's re-open — carries the new token. SSE streams are authenticated the same way (by default the `Authorization` header). |
| `(set-auth-token-injector! f)` | Registers `(fn [request token] -> request)` — how the token goes onto the cljs-ajax request map (`:uri :method :params :headers ...`). Default `bangmod.http-api.auth/bearer-injector`: `Authorization: Bearer <token>` unless the call set `:authorization` itself. `nil` restores the default. SSE streams go through it too, with a `{:uri :method :params :headers :with-credentials}` map. |
| `(set-token-stale-handler! f)` | Registers a 0-arg fn returning a channel, called when a 401 carries `{:reason "token-stale"}`. The library waits for one take from that channel, which completes when the channel delivers a value (any value; it is ignored) or closes, then retries the request exactly once. Concurrent stale requests share one reload. No handler registered ⇒ a request's 401 passes through unchanged. An SSE stream refused as `token-stale` reloads through it, then re-opens. See [Auth](#auth). |
| `(set-unauthorized-handler! f)` | Registers a 1-arg fn called with the failed result when a request comes back 401 for any reason other than `token-stale` — the session is over, not merely out of date. Runs once per such response, beside delivering the result to the caller. Also called once for an SSE stream refused with such a 401, which is then not re-opened. No handler registered ⇒ the 401 passes through unchanged. |
| `(init)` | Wires re-frame integration: every endpoint's slot is mirrored at `[:_http-api :data api-name endpoint-name]` in the app-db. Optional — `execute`/`raw-execute`/`subscribe`/`get-data-reaction` work without it. |
| `(get-data-reaction api-name endpoint-name)` | Reagent reaction over an endpoint's slot, without firing anything: `@(http-api/get-data-reaction :account :get)`. A request endpoint's slot holds the answer to the latest request sent to it (an answer to an earlier request never replaces it) and is `nil` before the first one; unlike what `execute` returns, it also shows what was answered before you asked. An `:sse` endpoint's slot shows the newest stream still open on it, and is `nil` when none is ([details](#a-component-without-the-handle)). Throws if the endpoint was never declared. |

`bangmod.http-api.retry`: the pure decision functions behind the two 401 hooks and the SSE
reconnect. They are public and safe to call, and they load without ajax or a browser, so you
can unit test them under `:node-test`.

| Function | Decides |
| --- | --- |
| `(token-stale-401? result)` | Is this failed result a 401 with `{:reason "token-stale"}`, meaning reload the token and retry once? This is what triggers `set-token-stale-handler!`. |
| `(session-over-401? result)` | Is this failed result a 401 that a token reload cannot fix (any 401 that is not `token-stale`)? This is what triggers `set-unauthorized-handler!`. |
| `(reload-before-reopen? reason)` | Must the token be reloaded before re-opening an SSE stream the server closed with this `reconnect` reason? True only for `"token-stale"`. |

`result` is a `raw-execute` channel result (`{:success? false :data {:status 401 :response
{...}}}`; the failed body sits under `[:data :response]`).

`endpoints-spec` per-endpoint keys:

- `:method` — `:get` (the default), `:post`, `:put`, `:patch`, `:delete`, or `:sse` (opened with
  `execute` or `subscribe`, never `raw-execute`; `:request-format`/`:response-format`/`:timeout` don't apply).
- `:uri` — path, may contain `:param` placeholders (`"/api/leaves/:id"`); substituted
  values are percent-encoded.
- `:with-credentials` — `true` to send cookies on cross-origin requests.
- `:request-format` — `:json`, `:url`, `:transit`, `:raw`. Required for every method but `:get`,
  a `:delete` without parameters included, unless the call passes `:body`; without it the call
  throws.
- `:response-format` — `:json` (the default), `:text`, `:transit`, `:raw`. With `:json`, a `200`
  with an empty body cannot be parsed and counts as a failure: answer `204` (a success, with
  `:data nil`) or declare `:text`.
- `:timeout` — ms, default `10000`.

`:_options` is reserved and cannot be an endpoint name.

## `raw-execute`: the request as a value

When you need *this* request's result — a go block, an event handler, an error branch, a
form submission — `raw-execute` returns a `core.async` channel delivering exactly one map:
`{:success? true :data <parsed response body>}` on success, or
`{:success? false :data <cljs-ajax error map>}` on failure (that shape — `:status`,
`:response`, ... — is [cljs-ajax's](https://github.com/JulianBirch/cljs-ajax), not this
library's).

A command is the typical case. Declare it as an endpoint of its own, next to the reads:

```clojure
(defapi :account
  {:base-url "https://api.example.com"}
  {:get        {:method :get  :uri "/api/account/me" :response-format :json}
   :changes    {:method :sse  :uri "/api/account/me"}
   :auto-renew {:method :post :uri "/api/commands/account/set-auto-renew"
                :request-format :json :response-format :json}})
```

One function for the whole app turns a request into its outcome, a promise of `nil` or an error
message:

```clojure
(ns myapp.api.submit
  (:require [clojure.core.async :as a]
            [bangmod.http-api.core :as http-api]))

(defn submit-request
  "Fires the request. A promise of nil on success, of an error message on failure."
  [api endpoint opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http-api/raw-execute api endpoint opts)
               (fn [{:keys [success? data]}]
                 (resolve (when-not success?
                            (or (get-in data [:response :message]) "Request failed"))))))))
```

Keep the fallback message: a network failure has no `:response`, and a bare `nil` would report
success. That promise is what a [form submission](form.md#submitting) dispatches:

```clojure
(form/create-form-submission renewal-form [_ {:keys [enabled]} dispatch]
  (dispatch (submit-request :account :auto-renew {:params {:enabled enabled}})))
```

The command reports only whether it worked. What it changed reaches the screen through the `:sse`
endpoint that shows it, here `:changes`; there is no need to `execute` the `:get` again.

`raw-execute` fills the endpoint's slot, as `execute` does, by the same latest-request-wins rule.
The channel always delivers its own request's result, superseded or not, which is why
`submit-request` reads the channel and not the slot. A command writes only its own endpoint's slot:
`:get` and `:changes` keep what they hold until an answer or a frame of their own arrives.

### Uploading a file

`:params` goes through the endpoint's `:request-format`; a multipart upload must not. Pass
the `js/FormData` as `:body` instead — it is sent as-is, no format is applied and no
`Content-Type` is set, so the browser writes the multipart boundary itself:

```clojure
(defapi :document {:base-url "/api"}
  {:upload {:method :post :uri "/documents" :response-format :json}})

(defn upload! [file]
  (let [form-data (doto (js/FormData.) (.append "file" file))]
    (http-api/raw-execute :document :upload {:body form-data})))
```

`:body` wins over `:params` and `:request-format` when both are given; `:path-params`,
`:headers` and the auto-injected token still apply.

## `subscribe` / `unsubscribe!`: a stream outside a component, or with callbacks

To *render* a stream, `execute` it and deref it, as in
[In a reagent component](#in-a-reagent-component). `subscribe` is what `execute` calls for an
`:sse` endpoint; both take the same options and return the same handle.

A stream that lasts as long as the login still belongs to a component: the one that is on screen
for as long as the user is logged in. `execute` it there and pass the value down:

```clojure
(defn signed-in [user-id]                            ; render as ^{:key user-id} [signed-in user-id]
  (r/with-let [account (http-api/execute :account :changes)]
    [:main [header (:data @account)] [router-views/matched-route-panel]]
    (finally (http-api/unsubscribe! account))))
```

Reach for `subscribe` by name only when no component can own the stream:

```clojure
(defonce session-stream (atom nil))                  ; the handle, kept to close the stream

(defn start! []                                      ; at login
  (reset! session-stream
          (http-api/subscribe :account :changes
            {:on-error (fn [msg] (js/console.warn "account stream:" msg))})))

(defn stop! []                                       ; at logout
  (http-api/unsubscribe! @session-stream)
  (reset! session-stream nil))
```

### A component without the handle

Pass it the value as an argument. Where that is impractical, it can read the endpoint's slot:

```clojure
(defn account-name []
  [:span (:name (:data @(http-api/get-data-reaction :account :changes)))])
```

The slot shows the newest stream still open on the endpoint. It is `nil` when none is open, and
when a second stream opens it shows that one, empty until its first frame. So read the slot of an
endpoint that has one stream, opened by a component that stays on screen. Never let the slot
decide whether the component that opens the stream is mounted: it would close the stream, empty
the slot and mount again, in a loop.

### Options and callbacks

`opts` may be left out. `:path-params` fills the URI's `:param` placeholders, as for a
request. `:params` are query parameters: a stream is always a GET, so there is no body.
`:headers` is not an option here; to change what a stream sends, use the token injector.

The callbacks are for doing something when the stream connects, delivers a frame or fails.
None of them is needed to show data or connection status, which `@handle` already has:

- `:on-open` — `(fn [])`, called on **every** connection including the first, once the server
  has accepted it and before any of its frames is delivered.
- `:on-message` — `(fn [data])`, called once per delivered frame, when `(:data @handle)` already
  holds it. Use it for an action the frame triggers, such as clearing a command's pending
  state. `data` is the frame's `data` parsed as JSON (keywordized), or the raw string if it
  isn't JSON.
- `:on-error` — `(fn [msg])`, called when a connection fails, when `@handle` already has
  `:connected? false` and the same message under `:error`. `msg` is `"HTTP <status>"` (the
  server refused the stream, or answered a `200` that is not an event stream), `"connection
  lost"` (a network error, or the server ended the stream) or `"unauthorized"` (a 401 that is not
  `token-stale` — see below). A `reconnect` event or a `token-stale` 401 is a routine re-open: it
  does not call `:on-error`, and `@handle` does not change.

No callback runs before `subscribe` returns, and none runs after `unsubscribe!`. One that
throws is reported to the console; the stream carries on.

`:events` lists the SSE `event:` names to deliver, default `["changed"]`; a list you pass
replaces the default. Unnamed frames always arrive. A frame under any other name is dropped: it
reaches neither `:on-message` nor `:data`, so this must match what the server emits.
`reconnect` is the library's own control event and is never delivered.

`:message-count` is the number of frames this stream has delivered. It exists because two
consecutive frames can be equal (a snapshot resent after a reconnect), and without it nothing
in `@handle` would change.

`(unsubscribe! handle)` aborts the connection and cancels any pending reconnect. It is safe on
an already-closed handle and a no-op on anything that isn't a subscription — the reaction
`execute` returns for a request, `nil` — so cleanup code can pass whatever it was handed. The
endpoint's slot then falls back to the newest stream still open on it, or to `nil`; the handle
itself keeps its last state.

### Reconnecting

Owned by the library, not your code. A stream is a `fetch` with `Accept: text/event-stream`
and the usual auth header, so the library sees the response status and acts on it:

| Response | What happens |
| --- | --- |
| `200` + `Content-Type: text/event-stream` | Connected: `:connected? true`, `:on-open` fires, the backoff resets. |
| `401` with body `{"reason": "token-stale"}` | The token is reloaded through `set-token-stale-handler!`, then the stream re-opens with the new one. |
| any other `401` | The session is over: `set-unauthorized-handler!` is called once (with `{:success? false :data {:status 401 :response <body>}}`, the shape a failed request has), `:on-error` gets `"unauthorized"`, the stream leaves the endpoint's slot, and it is **not** re-opened. |
| anything else — another status, a `200` that isn't `text/event-stream`, a network error, the server ending the stream | `:on-error` gets the message and the stream re-opens on a backoff of 1 s doubling to a 30 s cap. |

Every re-open re-reads the token from `set-auth-token-provider!`. A `retry:` field from the
server raises every later delay to at least that many ms, never lowers it. Once the stream has
sent an `id:`, re-opens carry it as `Last-Event-ID`. The handle keeps its last `:data` while
the library reconnects, so the screen does not go blank, and `:on-open` fires again on success.

The server can also end a connection on purpose by sending a `reconnect` event whose data
is `{"reason": "..."}` — a connection deadline, load shedding. The client re-opens on the
same backoff (1 s after a healthy connection). One reason is special: `"token-stale"` goes
through `set-token-stale-handler!`'s reload first, because re-opening with the same refused
token would loop.

What a new connection delivers is the server's choice, not something the library asks for or
checks. A **snapshot stream** sends the current state as the first frame of every connection,
so whatever was missed while disconnected is replaced, not replayed, and a component rendering
the latest frame is current again by itself. For that to leave no gap, the server has to start
listening for changes before it reads the state it sends. A server that only sends changes as
they happen has to make up for the missed ones itself, from `Last-Event-ID`.

## Gotchas

- **A request endpoint's slot outlives the component that filled it.** `get-data-reaction` and
  app-db show the last answer whoever asked for it: after another user logs in, still the previous
  user's, until a new answer arrives, and its `:data` even after that if the new request fails.
  What `execute` returns starts empty, so render that.
- **Requests are "latest request wins".** Only the latest request's answer is shown, by the slot
  and by what `execute` returned: fire `:get` for id 1, then for id 2, and id 1 answering last does
  not put id 1 back on screen. So two concurrent calls to one endpoint with different params cannot
  both be read that way — read each one's result off its `raw-execute` channel.
- **`:on-open` fires on every connection, not just the first.** It carries no data, and nothing
  needs loading there: on a snapshot stream the current state is the frame that follows it.
- **Always pair `execute` on an `:sse` endpoint (or `subscribe`) with `unsubscribe!`** in the
  `finally` of the `with-let` — a stream that outlives its component leaks a connection and a
  pending reconnect timer.
- **A first render that React throws away leaves its stream open.** `r/with-let` opens the stream
  while rendering, and its `finally` runs on unmount, so a component that never got mounted is
  never cleaned up. React does this when something else inside the same `Suspense` boundary
  suspends on the first render, or when something inside the same error boundary throws. Give a
  part that can suspend a `Suspense` boundary of its own, inside the component that opens the
  stream. Until the page is reloaded such a stream also counts as open on its endpoint, so
  `get-data-reaction` can fall back to it; no other stream's own handle ever shows its frames.
- **A request with a stale token is retried at most once.** A second `token-stale` after the
  reload is delivered to the caller and does *not* call the unauthorized handler: the library does
  not decide that "stale twice" means the session is over. A stream has no caller to hand it to,
  so it reloads and re-opens each time, on the growing backoff.
- **`:body` skips `:request-format` entirely** — no `Content-Type` is set. For a JSON body
  keep using `:params`; `:body` is for what the browser must encode itself (`js/FormData`).
- **`raw-execute` on an `:sse` endpoint (and `subscribe` on anything else) throws
  immediately**, naming the mismatch, rather than failing somewhere inside the transport.
