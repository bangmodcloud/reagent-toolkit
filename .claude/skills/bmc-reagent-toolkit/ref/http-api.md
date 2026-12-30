# HTTP and SSE reference

`bangmod.http-api.core` as `http`, version 0.10.1. Examples use the `:projects` endpoints,
`request` and `outcome` from [SKILL.md](../SKILL.md#canonical-code).

- [API](#api)
- [Which state am I reading?](#which-state-am-i-reading)
- [Declare endpoints](#declare-endpoints)
- [HTTP reads](#http-reads)
- [One request's result](#one-requests-result)
- [SSE streams](#sse-streams)
- [Auth hooks and 401](#auth-hooks-and-401)
- [Common mistakes](#common-mistakes)

## API

`opts` is optional everywhere. `execute`, `raw-execute` and `subscribe` throw "Endpoint not
found" for an undeclared endpoint.

| Call | Returns |
| --- | --- |
| `(http/defapi api {:base-url "/api"} {ep spec})` | Registers endpoints. Ignore the return value. |
| `(http/execute api ep opts)` | HTTP: a reaction. SSE: a stream handle. |
| `(http/raw-execute api ep opts)` | A channel that delivers one result and never closes, so take once. Throws on SSE. |
| `(http/subscribe api ep opts)` | The same handle as `execute` on SSE. Throws on HTTP. |
| `(http/unsubscribe! x)` | nil. Closes a stream handle and cancels its reconnects. Safe to repeat. No effect on an HTTP reaction or nil. |
| `(http/get-data-reaction api ep)` | A reaction over shared endpoint state. Sends nothing. Throws if undeclared. |
| `(http/init)` | Mirrors all shared endpoint state into app-db at `[:_http-api :data api ep]`. Optional, call once. |
| `(http/set-auth-token-provider! f)` | See [auth hooks](#auth-hooks-and-401), also for the three other setters. |

## Which state am I reading?

| | HTTP reaction from `execute` | SSE handle | Shared state from `get-data-reaction` or `http/init` |
| --- | --- | --- | --- |
| Covers | This request and every later one to `[api ep]`, by any caller, with any params | This stream only | Everything on `[api ep]`, for any ID or user |
| Before the first answer | `nil` | A full map with `:message-count 0` | HTTP: whatever the last answer was. SSE: the newest open stream, `nil` if none is open |
| While refreshing or reconnecting | Keeps its value | Keeps its value | Keeps its value |
| After a failure | `:error` is a cljs-ajax map. `:data` stays only if it arrived since this `execute` | `:error` is a string. Last `:data` stays | HTTP: last good `:data` stays, **even another user's** |
| `execute` again | This same reaction updates | A **second stream** opens. This handle is unaffected | Follows the newest |
| Cleanup | None. The request is not cancelled | `unsubscribe!` required | None |

- Only the latest request sent to an HTTP endpoint publishes its answer. Older answers are
  dropped from reactions in any arrival order, but each still reaches its own `raw-execute`
  channel.
- The unit of sharing is the endpoint **name**. Two names with the same `:uri` do not affect
  each other.
- Prefer passing the owner's value to children over reading shared state. Never mount a
  stream's owner only while the shared value is empty: opening and closing would loop.

## Declare endpoints

`defapi` runs at load, so require its namespace at startup. Hot reload keeps removed
endpoints until a full reload. `:_options` is a reserved endpoint name.

| Endpoint key | Meaning |
| --- | --- |
| `:uri` | Appended to `:base-url` as is, so put the joining slash on one side only. `:id` marks a placeholder. |
| `:method` | `:get` (default), `:post`, `:put`, `:patch`, `:delete` or `:sse`. |
| `:request-format` | `:json`, `:url`, `:transit` or `:raw`. Every method but GET throws without it, **even a DELETE with no body**, unless the call passes `:body`. |
| `:response-format` | `:json` (default, keyword keys), `:text`, `:transit` or `:raw`. `:raw` gives a string, not a Blob. |
| `:timeout` | Milliseconds, 10000 by default. |
| `:with-credentials` | `true` sends cookies cross-origin. Works for streams too. |

SSE ignores both formats and the timeout.

| Call option | Meaning |
| --- | --- |
| `:path-params` | Fills placeholders, percent-encoded. A missing one is **not an error**: the URL keeps the literal `:id`. Nil becomes an empty segment. |
| `:params` | Query for GET and SSE, body for other methods. |
| `:headers` | HTTP only, for example `{:x-request-id "…"}`. |
| `:body` | HTTP only. A prebuilt body that replaces `:params` and the format. |

- A `:json` write without `:params` sends `null`. Pass `{}` if the server wants an object.
- For a query string on a write, put a placeholder in the URI: `"/projects?dry-run=:dry"`.
- GET sends `{:ids [1 2]}` as `ids=1&ids=2` and a keyword by its name. **SSE does neither**:
  it sends the printed form, `[1 2]` or `:open`. Give streams strings, numbers or booleans.
- GET sends a nil param as the text `null`. Remove nil entries.
- Multipart upload: `{:body (doto (js/FormData.) (.append "file" file))}`. Do not set
  Content-Type. The browser adds the boundary.

## HTTP reads

| `@result` | When |
| --- | --- |
| `nil` | No answer since this `execute`. Test this for loading, not `:data`. |
| `{:success? true :data body}` | Success. `:data` is nil for a 204. |
| `{:success? false :error error-map}` | Failed with nothing to fall back on. |
| `{:success? false :error error-map :data body}` | A later refresh failed. `body` is the last good one. |

Failures are not retried automatically, except a [stale token](#auth-hooks-and-401).
`execute` again from a handler, discard the return value, and the first reaction updates.

### Change the query of a mounted view

Later requests reach the first reaction and the latest request wins, so typing fast is safe.

```clojure
(http/defapi :catalog {:base-url "/api"}
  {:search {:uri "/projects"}
   :card   {:uri "/projects/:id"}
   :signal {:method :sse :uri "/projects/:id/signals"}})

(defn project-search []
  (r/with-let [search! #(http/execute :catalog :search {:params {:q %}})
               result  (search! "")]
    [:div
     [:input {:type "search" :aria-label "Search"
              :on-change #(search! (.. % -target -value))}]
     [:ul (for [{:keys [id name]} (:data @result)]
            ^{:key id} [:li name])]]))
```

If the screen must not show the previous ID's data while loading, key the owner instead.

### Show several IDs of one endpoint

Give each instance its own result from `raw-execute`. This is the one HTTP case that needs a
local atom. Use an endpoint name of its own, here `:card`, or these requests also update
every mounted `:detail` reaction.

```clojure
(defn project-card [id]
  (r/with-let [result (r/atom nil)
               _      (a/take! (http/raw-execute :catalog :card {:path-params {:id id}})
                               #(reset! result %))]
    (let [{:keys [success? data] :as response} @result]
      (cond
        (nil? response) [:p "Loading…"]
        success?        [:h2 (:name data)]
        :else           [:p {:role "alert"} "Could not load."]))))
```

### Refresh after a command

A command updates only its own endpoint. If a stream publishes the change, do nothing.
Otherwise `execute` the read again in the command's `.then`, as in
[form.md](form.md#use-the-response).

## One request's result

The channel delivers `{:success? true :data body}` or `{:success? false :data error-map}`.
Read it with `a/take!`, or `a/<!` inside `a/go`. Taking from `execute` throws.

| Failure | `error-map` |
| --- | --- |
| Error status with a parsed body | `{:status 409 :failure :error :response {:message "…"}}` |
| Error status, body not JSON | `{:status 500 :failure :error :response nil :parse-error {…}}` |
| **Success status, body empty or not JSON** | `{:status 200 :failure :parse :response nil :original-text ""}` |
| Timeout | `{:status -1 :failure :timeout}` |
| Network error | `{:status 0 :failure :failed}` |

- Always give a message fallback: `:response` can be nil or absent.
- With `:json`, an empty 200, 201 or 202 is a failure even though the server did the work.
  Only 204 and 205 may be empty. Use `:response-format :text` if the server cannot change.

## SSE streams

```clojure
{:sse? true :connected? false :message-count 0
 :data nil :last-message nil :error nil}          ; a new handle
```

| Key | Meaning |
| --- | --- |
| `:data` | Latest delivered frame: JSON with keyword keys, or the raw string if it does not parse. `:last-message` is an older name for it. |
| `:message-count` | Frames this stream delivered, equal ones included. Reconnects do not reset it. |
| `:connected?` | True once the server accepts, perhaps before any frame. |
| `:error` | `"HTTP <status>"`, `"connection lost"` or `"unauthorized"`. Cleared by the next successful open. |

Only `"unauthorized"` is final. After every other error, a 404 included, the client keeps
reconnecting until `unsubscribe!`. `:data` stays through errors, so in a `cond` test errors
that must hide it, such as `"unauthorized"`, before `message-count`.

`execute` and `subscribe` take `:path-params`, `:params` and these options.

| Option | Behavior |
| --- | --- |
| `:events` | Named events to deliver. Replaces the default `["changed"]`. Unnamed events and `"message"` always arrive. Others are dropped without a trace. `"reconnect"` is reserved. |
| `:on-open` | `(fn [])` on every connection, reconnects included, before its first frame. |
| `:on-message` | `(fn [data])` after the handle updates. For side effects, not for rendering. |
| `:on-error` | `(fn [message])` with the `:error` string. |

### Lifecycle

- The stream opens in the `with-let` binding. Changed arguments need a new key. Use
  `^{:key [user-id id]}` if the owner can stay mounted across a login, because an open stream
  keeps the identity it connected with.
- If React discards a first render, `finally` may never run and the stream leaks. Keep the
  owner mounted and put Suspense and error boundaries inside it, around the children.
- Share one stream by opening it in the common parent and passing `(:data @stream)` down.
- Closing leaves the handle's last state as it was, `:connected?` included.

### A stream that only signals a change

When frames say "something changed" instead of carrying the state, use the callbacks to
refresh an HTTP read and render that. `:on-open` covers changes missed during a gap.

```clojure
(defn signalled-project [id]
  (r/with-let [opts     {:path-params {:id id}}
               refresh! #(http/execute :projects :detail opts)
               project  (refresh!)
               signal   (http/execute :catalog :signal
                          (assoc opts :on-open refresh! :on-message (fn [_] (refresh!))))]
    [:h1 (or (:name (:data @project)) "Loading…")]
    (finally (http/unsubscribe! signal))))
```

### Own a stream outside a component

```clojure
(defonce active-stream (atom nil))

(defn stop! []
  (http/unsubscribe! @active-stream)
  (reset! active-stream nil))

(defn watch-project! [id]
  (stop!)
  (reset! active-stream
          (http/subscribe :projects :changes
            {:path-params {:id id}
             :on-error #(js/console.warn "project stream:" %)})))
```

Call `stop!` on logout.

### Server contract

- Answer the GET with 200 and `Content-Type: text/event-stream`. End each event with a blank
  line. Cross-origin, CORS must allow `Authorization` and `Last-Event-ID`.
- Each frame replaces `:data`, so a list view needs the whole list in every frame.
- **Rendering `(:data @stream)` as the current state relies on the server sending the current
  snapshot on every connection**, reconnects included. Confirm that it does. Without it the
  view keeps the old `:data` after a gap while `:connected?` is true and `:error` is nil.
- Event IDs alone do not guarantee complete data. On a reconnect the same handle sends the last
  nonempty ID as `Last-Event-ID`, and nothing tells the client whether the server used it. They
  help only if the server really replays what was missed **and** the consumer processes the
  replay as the contract requires. `:data` holds only the last replayed frame, which is enough
  for snapshots. For deltas every frame counts, in order, and only `:on-message` sees them all.
- If the server offers neither, use the [signal pattern](#a-stream-that-only-signals-a-change).

| What happens | Client |
| --- | --- |
| Other status, wrong content type, network loss, or the server ends the stream | Sets `:error`, `:connected? false`, calls `:on-error`, reopens on the backoff. |
| `event: reconnect` with data | Reopens on the backoff. State and `:on-error` untouched. For `{"reason":"token-stale"}` it refreshes the token first. |
| 401 | See [below](#auth-hooks-and-401). |

Backoff doubles from 1 s to 30 s and resets on a successful open. The server's `retry:` value
is a minimum.

## Auth hooks and 401

Set each hook once at startup. For a complete login flow see
[integration.md](integration.md#session).

| Hook | Contract |
| --- | --- |
| `(http/set-auth-token-provider! (fn [] token))` | Read on every request, retry and stream open. Adds `Authorization: Bearer <token>`. Nil sends no header. A call's own `:headers {:authorization …}` wins, as a keyword key. |
| `(http/set-auth-token-injector! (fn [request token] request))` | Puts the token elsewhere, for example `(assoc-in request [:headers :x-api-key] token)`. Used for HTTP and SSE. Nil restores the default. |
| `(http/set-token-stale-handler! (fn [] channel))` | Refreshes the token. |
| `(http/set-unauthorized-handler! (fn [result] …))` | The session is over. `result` is `{:success? false :data {:status 401 …}}`. |

| Response | HTTP | SSE |
| --- | --- | --- |
| 401 whose JSON body has `"reason": "token-stale"` | Waits for the stale handler, resends once, and delivers that answer. Without a handler the failure is delivered. | Refreshes and reopens. Without a handler it keeps reopening with the refused token and reports no error. |
| Any other 401, **a rejected login included** | Calls the unauthorized handler, then delivers the failure as usual. | Ends the stream with `"unauthorized"` and calls the handler once. |

- The stale handler must return a core.async channel that delivers or closes **even when the
  refresh fails**, and must not throw. A promise counts as already complete. Concurrent stale
  callers share one refresh.
- The refresh request carries the stale token too. If its endpoint answered `token-stale`,
  every waiting caller would hang, so the server must ignore that header there.
- A second `token-stale` after the retry goes to the caller, not to the unauthorized handler.
- With `:text` or `:raw` the reason is not parsed, so every 401 ends the session.

## Common mistakes

| Symptom | Cause and fix |
| --- | --- |
| Requests repeat on every render | `execute` is in the render body. Move it to `with-let`. |
| An SSE view shows nothing, not even loading | It tests `(nil? @stream)`. Test `:message-count`. |
| Two cards show the same record | Both read one HTTP endpoint. See [several IDs](#show-several-ids-of-one-endpoint). |
| The old ID's data stays after navigation | The owner has no key. |
| Open connections pile up | Missing `unsubscribe!`, or an SSE "retry" button calls `execute` again. |
| Frames are sent but `:message-count` stays 0 | The event name is not in `:events`. |
| A successful POST is reported as a failure | Empty body with `:json`. Return 204 or use `:text`. |
| "unrecognized request format" | A write or DELETE without `:request-format`. |
| The error message is nil | It reads `:error` on a channel result or `:data` on a reaction. |
