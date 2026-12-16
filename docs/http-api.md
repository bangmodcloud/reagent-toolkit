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
  {:get     {:method :get :uri "/api/account/me" :response-format :json}
   :changes {:method :sse :uri "/api/account/me"}})
```

### In a reagent component

`execute` fires the request and returns the endpoint's reaction. Call it where a form-2
component sets up — it runs once on mount — and deref in the render fn:

```clojure
(ns myapp.feature.account.view
  (:require [bangmod.http-api.core :as http-api]
            [reagent.core :as r]))

(defn account-card []
  (let [account (http-api/execute :account :get)]   ; request fires once, here
    (fn []
      (if-let [acct (:data @account)]
        [:div (:name acct)]
        [:div "Loading..."]))))
```

The reaction holds `nil` until the first response, then `{:success? true :data <parsed
body>}`; after a failed call it keeps the last good `:data`, flips `:success?` to `false` and
adds `:error <cljs-ajax error map>`. It is the endpoint's shared slot, so any other call
against `:account/:get` updates it too — and re-rendering never re-fires it, because the
call sits outside the render fn. The slot holds the answer to the latest request sent to the
endpoint: an answer to an earlier request never replaces it, whichever order the answers
arrive in (see Gotchas).

On an `:sse` endpoint `execute` opens the stream instead and returns the subscription handle.
A stream has to be closed when the component goes, so open it in `r/with-let` and close it in
the `finally`. Make this your default for rendering a stream:

```clojure
(defn account-live []
  (r/with-let [frame (r/atom nil)                           ; the latest frame of *this* stream
               live  (http-api/execute :account :changes    ; opens once, here
                                       {:on-message #(reset! frame %)})]
    (if-let [acct @frame]
      [:div (:name acct)
       (when-not (:connected? @live) [:span "reconnecting…"])]
      [:div "Loading..."])
    (finally (http-api/unsubscribe! live))))
```

The handle derefs to `{:sse? true :connected? bool :data <latest frame> :message-count n
:error <message or nil>}`, so `(:data @live)` is a frame too, but not necessarily one from this
stream. It reads the endpoint's shared slot, and closing a stream does not clear that. When
Alice logs out and Bob logs in without a page reload, Bob's new stream derefs to Alice's last
frame until his own first frame arrives. `frame` starts empty on every mount and only this
stream writes to it, so Bob sees "Loading..." instead. See
[Switching id or user](#switching-id-or-user).

`unsubscribe!` on anything that isn't a subscription is a no-op, so the `finally` line is the
same whichever method the endpoint has.

### Auth

Attach a token to every request automatically, once at boot:

```clojure
(http-api/set-auth-token-provider! (fn [] @auth/access-token))
```

By default it goes out as `Authorization: Bearer <token>` (a call that sets its own
`:authorization` header keeps it). SSE streams are authenticated the same way — the same
header, re-read on every (re)open — so the server authenticates a stream route exactly like
any other route; the token is never put in a stream's URL. If your API wants the token
somewhere else, register an injector — a function over the finished request map, called
whenever the provider returned a token (streams go through it too):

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
The caller still receives the 401 either way, so its own error branch renders as it would
have. Both hooks apply to SSE streams too: a stream refused with `token-stale` reloads and
re-opens, and a stream refused with any other 401 calls the unauthorized handler once and
stays closed (see [Reconnecting](#reconnecting)).

## API reference

`bangmod.http-api.core`:

| Function | Description |
| --- | --- |
| `(defapi api-name options endpoints-spec)` | Declares one named REST/SSE API. `options` is `{:base-url "..."}`. `endpoints-spec` is `endpoint-name -> spec` — see below. |
| `(execute api-name endpoint-name opts?)` | Request endpoint: fires it, returns the endpoint's reaction (`raw-execute` + `get-data-reaction`), `opts` as for `raw-execute`. `:sse` endpoint: opens the stream, returns the subscription handle, `opts` as for `subscribe`. Either way `(:data @x)` is the latest body/frame in the endpoint's shared slot, whichever call or stream put it there. |
| `(raw-execute api-name endpoint-name opts?)` | Fires one request, returns a channel with `{:success? bool :data ...}`. `opts`: `:path-params` (fills `:param` in the URI), `:params` (query/body), `:body` (a prebuilt body sent as-is — a `js/FormData` for multipart; wins over `:params` and `:request-format`), `:headers` (overrides the auto-injected token for that call). The channel always delivers this request's own result, even when a later request has superseded it for the slot. The reaction/re-frame slot holds the answer to the latest request sent to the endpoint, and keeps the last successful `:data` across failures — a failed latest call sets `:success? false` and puts the failure under `:error` there. |
| `(subscribe api-name endpoint-name opts?)` | Opens a live subscription against an `:sse` endpoint, returns a handle that derefs to `{:sse? true :connected? bool :data <latest frame> :message-count n :error msg-or-nil}`. `opts`: `:path-params`, `:params` (query parameters), `:on-open` (0-arg, on every connection including the first — see Gotchas), `:on-message` (1-arg, parsed frame data), `:on-error` (1-arg, message string), `:events` (extra named SSE event types delivered to `:on-message`, default `["changed"]` — unnamed frames always arrive). |
| `(unsubscribe! handle)` | Closes the connection, cancels any pending reconnect. Safe on an already-closed handle; a no-op on anything that isn't a subscription (a plain-request reaction, `nil`), so a component can pass whatever `execute` returned. |
| `(set-auth-token-provider! f)` | Registers a 0-arg fn returning the access token (or `nil`); whenever it returns one, the injector puts it on the request. Read fresh on every attempt, so a retry after a token reload — or a stream's re-open — carries the new token. SSE streams are authenticated the same way (by default the `Authorization` header). |
| `(set-auth-token-injector! f)` | Registers `(fn [request token] -> request)` — how the token goes onto the cljs-ajax request map (`:uri :method :params :headers ...`). Default `bangmod.http-api.auth/bearer-injector`: `Authorization: Bearer <token>` unless the call set `:authorization` itself. `nil` restores the default. SSE streams go through it too, with a `{:uri :method :params :headers :with-credentials}` map. |
| `(set-token-stale-handler! f)` | Registers a 0-arg fn returning a channel, called when a 401 carries `{:reason "token-stale"}`. The library waits for one take from that channel, which completes when the channel delivers a value (any value; it is ignored) or closes, then retries the request exactly once. Concurrent stale requests share one reload. No handler registered ⇒ the 401 passes through unchanged. An SSE stream refused as `token-stale` reloads through it, then re-opens. |
| `(set-unauthorized-handler! f)` | Registers a 1-arg fn called with the failed result when a request comes back 401 for any reason other than `token-stale` — the session is over, not merely out of date. Runs once per such response, beside delivering the result to the caller. Also called once for an SSE stream refused with such a 401, which is then not re-opened. No handler registered ⇒ the 401 passes through unchanged. |
| `(init)` | Wires re-frame integration: every response/SSE update mirrors into `[:_http-api :data]` in the app-db. Optional — `execute`/`raw-execute`/`subscribe`/`get-data-reaction` work without it. |
| `(get-data-reaction api-name endpoint-name)` | Reagent reaction over an endpoint's stored slot, without firing anything: `@(http-api/get-data-reaction :account :get)`. `nil` before the first response. Holds the answer to the latest request sent to the endpoint; an answer to an earlier request never replaces it. Throws if the endpoint was never declared. |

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

- `:method` — `:get`, `:post`, `:put`, `:patch`, `:delete`, or `:sse` (opened with
  `subscribe` or `execute`, never `raw-execute`; `:request-format`/`:response-format`/`:timeout` don't apply).
- `:uri` — path, may contain `:param` placeholders (`"/api/leaves/:id"`); substituted
  values are percent-encoded.
- `:with-credentials` — `true` to send cookies on cross-origin requests.
- `:request-format` — `:json`, `:url`, `:transit`, `:raw`.
- `:response-format` — `:json`, `:text`, `:transit`, `:raw`.
- `:timeout` — ms, default `10000`.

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

Then send it and branch on its own result:

```clojure
(ns myapp.feature.account.command
  (:require [cljs.core.async :as a]
            [bangmod.http-api.core :as http-api]))

(defn set-auto-renew!
  "Sends the command, then calls `on-done` with nil on success or an error message."
  [enabled? on-done]
  (a/go
    (let [{:keys [success? data]} (a/<! (http-api/raw-execute :account :auto-renew
                                                              {:params {:enabled enabled?}}))]
      (if success?
        (on-done nil)
        (on-done (or (get-in data [:response :message]) "Could not update auto-renew."))))))
```

(When the command is a form, the same branch becomes the promise its submission body
dispatches — see [Submitting](form.md#submitting).)

For a request endpoint, `execute` is exactly `raw-execute` followed by `get-data-reaction`,
so `raw-execute` updates the endpoint's reaction slot too: the command's answer also lands in
`@(http-api/get-data-reaction :account :auto-renew)`, for every component bound to it. The
slot follows the same latest-request-wins rule as any other — send the command twice and it
holds the answer to the second, even if the first answers last. The channel always delivers
its own request's result, superseded or not, which is why the branch above reads the channel
and not the slot. A command writes only its own endpoint's slot: `:get` and `:changes` keep
what they hold until an answer or a frame of their own arrives.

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

## `subscribe` / `unsubscribe!`: the stream with callbacks

To *render* a stream, use the `r/with-let` component from
[In a reagent component](#in-a-reagent-component). `subscribe` is the callback API: use it to
*do* something when the stream connects, delivers a frame or fails. A UI can open a separate
stream for each read it needs to keep live, each with its own `:sse` endpoint and handle.

Whoever calls `subscribe` owns the handle it returns, and has to keep it to close the stream.
Here the owner is a session, which opens the stream at login and closes it at logout:

```clojure
(defonce account-stream (atom nil))                  ; the handle, kept for `stop!`

(defn start! []                                      ; at login
  (reset! account-stream
          (http-api/subscribe :account :changes
            {:on-error (fn [msg] (js/console.warn "account stream:" msg))})))

(defn stop! []                                       ; at logout
  (http-api/unsubscribe! @account-stream)
  (reset! account-stream nil))
```

`opts` may be left out. `:path-params` fills the URI's `:param` placeholders, as for a
request. `:params` are query parameters: a stream is always a GET, so there is no body. (The
token goes in the `Authorization` header, as for a request — never in the URL.) The rest:

- `:on-open` — `(fn [])`, called on **every** connection including the first, once the server
  has accepted it and before any of its frames is delivered. Use it for connection status.
- `:on-message` — `(fn [data])`, called once per delivered frame, after the frame is in the
  slot. Use it to keep the frame in the component that renders it, as `account-live` does, or
  for an action the frame triggers, such as clearing a command's pending state. There is no
  need to copy it into the app-db: after `init` the slot is mirrored there. `data` is the
  frame's `data` parsed as JSON (keywordized), or the raw string if it isn't JSON.
- `:on-error` — `(fn [msg])`, called when a connection fails, after the slot has
  `:connected? false` and the same message under `:error`. `msg` is `"HTTP <status>"` (the
  server refused the stream), `"connection lost"` (a network error, or the server ended the
  stream) or `"unauthorized"` (a 401 that is not `token-stale` — see below). A `reconnect`
  event or a `token-stale` 401 is a routine re-open and does not call it. Reconnect is not
  your job.
- `:events` — the SSE `event:` names to deliver, default `["changed"]`; a list you pass
  replaces the default. Unnamed frames always arrive. A frame under any other name is dropped:
  it reaches neither `:on-message` nor the slot, so this must match what the server emits.
  `reconnect` is the library's own control event and is never delivered.

No callback runs before `subscribe` returns, and none runs after `unsubscribe!`. One that
throws is reported to the console; the stream carries on.

`execute` on an `:sse` endpoint is `subscribe`, so it takes the same options. A component that
renders the stream and also reacts to it is the usual one with more callbacks in the map:

```clojure
(defn account-live []
  (r/with-let [frame (r/atom nil)
               live  (http-api/execute :account :changes
                       {:on-message #(reset! frame %)
                        :on-error   (fn [msg] (js/console.warn "account stream:" msg))})]
    (if-let [acct @frame]
      [:div (:name acct)
       (when-not (:connected? @live) [:span "reconnecting…"])]
      [:div "Loading..."])
    (finally (http-api/unsubscribe! live))))
```

Both return the subscription handle. Deref it for the stream's state —
`{:sse? true :connected? bool :data <latest frame> :message-count n :error <msg or nil>}` —
and pass it to `unsubscribe!` when its owner goes: in `r/with-let`'s `finally`, in
`:component-will-unmount` if you subscribed in `:component-did-mount`, or in a function like
`stop!` above when the owner isn't a component. The same slot backs
`get-data-reaction` and, after `init`, `[:_http-api :data api endpoint]` in the app-db, so
a component elsewhere can read the stream without holding the handle. It reads the last frame
from *any* stream on that endpoint, so do this only where a previous id's or user's frame
cannot be in the slot; otherwise pass the frame down as an argument. `:message-count`
exists because two consecutive frames can be equal (a snapshot resent after a reconnect) and
a reaction over an equal value does not re-fire.

`(unsubscribe! handle)` aborts the connection and cancels any pending reconnect. It is
safe on an already-closed handle and a no-op on anything that isn't a subscription — the
reaction `execute` returns for a request, `nil` — so cleanup code can pass whatever it was
handed.

### Switching id or user

`unsubscribe!` closes the stream but leaves its slot as it was, `:data` and `:connected?`
included. The slot belongs to the endpoint, not to one set of `:path-params` or one user, so a
stream opened for another id, or after another user logs in, derefs to the *previous* one's
last frame until its own first frame arrives. Render from state that belongs to one
subscription instead: an atom only its `:on-message` writes to.

```clojure
(defapi :project {:base-url "https://api.example.com"}
  {:changes {:method :sse :uri "/api/projects/:id"}})

(defn project-live [id]
  (r/with-let [frame (r/atom nil)                      ; this subscription's own latest frame
               live  (http-api/execute :project :changes
                       {:path-params {:id id}
                        :on-message  #(reset! frame %)})]
    (if-let [project @frame]
      [:div (:name project)]
      [:div "Loading..."])                             ; no frame for this id yet
    (finally (http-api/unsubscribe! live))))

(defn project-page [id]
  ^{:key id} [project-live id])                        ; a new id is a new component
```

Both parts are needed:

- **The `:key` remounts the component.** `r/with-let` runs its bindings once per mount, so
  without the key a new `id` would keep the old stream and the old frame. With it, a new `id`
  gets a new atom and a new stream, and the old component's `finally` closes the old one. Key by
  user id the same way if the component stays mounted across a change of user.
- **The atom keeps the two streams apart while they overlap.** On a remount the new component
  renders, and opens its stream, *before* the old one's `finally` runs. A frame of the old id
  that was already waiting can still be processed in between. It lands in the old component's
  atom, which is no longer on screen. After `unsubscribe!` nothing more is delivered.

Do not use `:message-count` for this. It counts the frames written to the endpoint's slot, from
every stream on that endpoint, so a late frame of the old id raises it exactly as the first
frame of the new one would.

Two components can also keep streams open on the same endpoint for different ids at the same
time: each renders its own atom. (`:connected?` and `:error` still come from the shared slot.)
On a stream that sends nothing until something changes, "Loading..." stays until that first
change.

### Reconnecting

Owned by the library, not your code. A stream is a `fetch` with `Accept: text/event-stream`
and the usual auth header, so the library sees the response status and acts on it:

| Response | What happens |
| --- | --- |
| `200` + `Content-Type: text/event-stream` | Connected: `:connected? true`, `:on-open` fires, the backoff resets. |
| `401` with body `{"reason": "token-stale"}` | The token is reloaded through `set-token-stale-handler!`, then the stream re-opens with the new one. |
| any other `401` | The session is over: `set-unauthorized-handler!` is called once (with `{:success? false :data {:status 401 :response <body>}}`, the shape a failed request has), `:on-error` gets `"unauthorized"`, and the stream is **not** re-opened. |
| anything else — another status, a `200` that isn't `text/event-stream`, a network error, the server ending the stream | `:on-error` gets the message and the stream re-opens on a backoff of 1 s doubling to a 30 s cap. |

Every re-open re-reads the token from `set-auth-token-provider!`. A `retry:` field from the
server raises the next delay to at least that many ms, never lowers it. Once the stream has
sent an `id:`, re-opens carry it as `Last-Event-ID`. `:on-open` fires again on success.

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

- **`:on-open` fires on every connection, not just the first.** Use it for connection status.
  It carries no data: on a snapshot stream the current state is the frame that follows it.
- **A slot outlives the stream that filled it.** `unsubscribe!` does not clear it, so after a
  switch of id or user it still holds the previous one's last frame. Render a stream from an
  atom its own `:on-message` fills — see [Switching id or user](#switching-id-or-user).
- **Always pair `subscribe` (or `execute` on an `:sse` endpoint) with `unsubscribe!`** in
  `component-will-unmount` / `with-let`'s `finally` — a subscription that outlives its
  component leaks a connection and a pending reconnect timer.
- **The slot is "latest request wins".** Each request is numbered per endpoint when it is
  sent, and only the latest one's answer is written into the slot. Fire `:get` for id 1, then
  for id 2, and id 1 answering last does not put id 1 back on screen; while id 2 is in flight
  the slot keeps whatever it held before. The superseded request's channel still gets its own
  result. So two concurrent calls to one endpoint with different params cannot both be read
  off the slot — read each one's result off its `raw-execute` channel.
- **A stale token retries at most once**, and concurrent stale requests share that one
  reload. With no `set-token-stale-handler!` registered, the 401 just reaches your callback
  like any other failure.
- **`set-unauthorized-handler!` does not replace the caller's error branch** — the 401 is
  delivered to the channel as well, so a loader that renders its own failure still does. A
  second `token-stale` after the reload is delivered the same way and does *not* fire the
  handler: the library does not decide that "stale twice" means the session is over.
- **`:body` skips `:request-format` entirely** — no `Content-Type` is set. For a JSON body
  keep using `:params`; `:body` is for what the browser must encode itself (`js/FormData`).
- **`raw-execute` on an `:sse` endpoint (and `subscribe` on anything else) throws
  immediately**, naming the mismatch, rather than failing somewhere inside the transport.
- **`:headers` on a call overrides the auto-injected `:authorization`**, not merges under it.
- **An SSE route authenticates from the `Authorization` header, like every other route.**
  The stream sends the same header a request does; nothing is put in the URL. For a
  cross-origin stream the server's CORS policy must allow the `Authorization` (and, once
  the stream sends ids, `Last-Event-ID`) request header: a request carrying either is
  preflighted.
- **A stream is not limited to one stale-token retry.** Each `token-stale` 401 on open
  reloads and re-opens on the growing backoff, since a stream has no caller to hand the
  failure to; only a 401 that is *not* `token-stale` stops it.
