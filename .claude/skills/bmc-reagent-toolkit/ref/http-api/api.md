# http-api: every call and what it returns

Aliases: `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

Reference for every public call of `bangmod.http-api.core`: its shape, what it returns, its
options and what it throws. It holds no recipes, so for working code open the task file named in
the last table.

## Choose the call

| Requirement | Use | Consume |
| --- | --- | --- |
| Show an HTTP response | `(http/execute api ep opts)` | Deref the reaction in render. |
| Show live updates | `(http/execute api ep opts)` on an `:sse` endpoint | Deref the handle in render. Close it on unmount. |
| One request's own result | `(http/raw-execute api ep opts)` | Take once from the channel. |
| A stream with no component owner | `(http/subscribe api ep opts)` | Keep the handle and call `http/unsubscribe!`. |

## Calls

`api` and `ep` are keywords. `opts` is optional everywhere.

| Call | What it does and returns |
| --- | --- |
| `(http/defapi api {:base-url "/api"} {ep spec})` | Registers endpoints. A function, so it runs when its namespace loads. Ignore the return value. |
| `(http/execute api ep opts)` | HTTP: sends the request and returns a reaction. SSE: opens the stream and returns its handle. |
| `(http/raw-execute api ep opts)` | Sends the request and returns a core.async channel that delivers one result and never closes. |
| `(http/subscribe api ep opts)` | Opens the stream and returns the same handle as `execute` on an `:sse` endpoint. |
| `(http/unsubscribe! x)` | Closes a stream handle and cancels its reconnects. Returns nil. Safe to repeat. No effect on an HTTP reaction or nil. |
| `(http/get-data-reaction api ep)` | Returns a reaction over the endpoint's shared state. Sends nothing. |
| `(http/init)` | Mirrors all shared state into re-frame app-db at `[:_http-api :data api ep]`. Optional, call once. |
| `(http/set-auth-token-provider! f)` | `f` is `(fn [] token)`, read on every request, retry and stream open. Nil sends no token. |
| `(http/set-auth-token-injector! f)` | `f` is `(fn [request token] request)`. Nil restores the default, `Authorization: Bearer <token>`. |
| `(http/set-token-stale-handler! f)` | `f` is `(fn [] channel)`. It refreshes the token after a 401 whose body has `"reason": "token-stale"`. |
| `(http/set-unauthorized-handler! f)` | `f` is `(fn [result])`, called for every other 401. |

## What throws

All of these throw at the call.

| Message | Thrown by | Cause |
| --- | --- | --- |
| `Endpoint not found: <ep> in API: <api>` | `execute`, `raw-execute`, `subscribe` | The endpoint is not declared, or the namespace with its `defapi` is not loaded. |
| `<api>/<ep> is an SSE endpoint — open it with execute; raw-execute is for requests` | `raw-execute` | The endpoint has `:method :sse`. |
| `<api>/<ep> is not an SSE endpoint — use execute, not subscribe` | `subscribe` | The endpoint is an HTTP one. |
| `No reaction for <api>/<ep> — was it declared with defapi?` | `get-data-reaction` | The endpoint is not declared. |
| `:_options is a reserved name and cannot be used as an endpoint` | `defapi` | An endpoint is named `:_options`. |
| `["unrecognized request format: " nil]` | `execute`, `raw-execute` | A method other than GET has no `:request-format` and the call has no `:body`. |

## Options

Endpoint keys, the `spec` of `defapi`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:uri` | Yes | | Path, appended to `:base-url` as is. `:id` marks a placeholder. |
| `:method` | No | `:get` | `:get`, `:post`, `:put`, `:patch`, `:delete` or `:sse`. |
| `:request-format` | For `:post`, `:put`, `:patch` and `:delete`, unless the call passes `:body` | | `:json`, `:url`, `:transit` or `:raw`. |
| `:response-format` | No | `:json` | `:json` with keyword keys, `:text`, `:transit` or `:raw`, which gives a string. |
| `:timeout` | No | `10000` | Milliseconds. |
| `:with-credentials` | No | `false` | `true` sends cookies cross-origin. Works for streams too. |

Call options, the `opts` of `execute`, `raw-execute` and `subscribe`. A stream ignores the
endpoint's `:request-format`, `:response-format` and `:timeout`, and the call's `:headers` and
`:body`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:path-params` | No | | Map that fills the placeholders, percent-encoded. |
| `:params` | No | | Map. The query for GET and SSE, the body for other methods. |
| `:headers` | No | | HTTP only. Map of extra request headers. |
| `:body` | No | | HTTP only. A prebuilt body. It replaces `:params` and `:request-format`. |
| `:events` | No | `["changed"]` | SSE only. Named events to deliver. The list replaces the default. Unnamed events and `"message"` always arrive. `"reconnect"` is reserved. |
| `:on-open` | No | | SSE only. `(fn [])` on every connection, before its first frame. |
| `:on-message` | No | | SSE only. `(fn [data])` after the handle updates. For side effects, not for rendering. |
| `:on-error` | No | | SSE only. `(fn [message])` with the `:error` string. |

## What a caller reads

| From | Value |
| --- | --- |
| HTTP reaction, no answer since this `execute` | `nil` |
| HTTP reaction, success | `{:success? true :data body}`. `:data` is nil for a 204. |
| HTTP reaction, failure | `{:success? false :error error-map}`, plus `:data` when a good answer arrived since this `execute`. |
| Channel of `raw-execute` | `{:success? true :data body}` or `{:success? false :data error-map}`. |
| SSE handle, always | `{:sse? true :connected? false :message-count 0 :data nil :last-message nil :error nil}` at first. `:data` is the latest frame, `:last-message` its older name. `:error` is nil, `"HTTP <status>"`, `"connection lost"` or `"unauthorized"`. |

`error-map` comes from cljs-ajax, for example `{:status 409 :failure :error :response {…}}`. The
other shapes are in [commands.md](commands.md).

| | HTTP reaction from `execute` | SSE handle | Shared state from `get-data-reaction` or `http/init` |
| --- | --- | --- | --- |
| Covers | This request and every later one to `[api ep]`, by any caller, with any params | This stream only | Everything on `[api ep]`, for any ID or user |
| Before the first answer | `nil` | A full map with `:message-count 0` | HTTP: whatever the last answer was. SSE: the newest open stream, `nil` if none is open |
| While refreshing or reconnecting | Keeps its value | Keeps its value | Keeps its value |
| After a failure | `:error` is a cljs-ajax map. `:data` stays only if it arrived since this `execute` | `:error` is a string. Last `:data` stays | HTTP: last good `:data` stays, **even another user's** |
| `execute` again | This same reaction updates | A **second stream** opens. This handle is unaffected | Follows the newest |
| Cleanup | None. The request is not cancelled | `unsubscribe!` required | None |

- Only the latest request sent to an HTTP endpoint publishes its answer. Older answers are dropped
  from reactions in any arrival order, but each still reaches its own `raw-execute` channel.
- The unit of sharing is the endpoint **name**. Two names with the same `:uri` do not affect each
  other.

## Rules for every view

- Call `execute` in an `r/with-let` binding. In the render body it sends a request, or opens a
  stream, on every render.
- Render from `(:data @x)`. Never copy it into another atom or app-db, and never fill one from
  `:on-message`. A copy shows stale data.
- Loading is `(nil? @x)` for HTTP and `(zero? (:message-count @x))` for SSE. An SSE handle is
  never nil, and `:data` can be nil or `false` in a good answer.
- Put `(finally (http/unsubscribe! x))` in the `with-let`. Without it a stream stays open after
  the view unmounts.
- `with-let` does not rerun when arguments change. Key the owner, `^{:key id} [view id]`, or the
  view stays on the first ID.
- A failure is in `:error` on a reaction and on a handle, and in `:data` on a channel result.

## Pure functions for tests

They run under Node. Treat every other namespace below `bangmod.http-api` as private.

| Call | Result |
| --- | --- |
| `(bangmod.http-api.sse/stream-url base-url uri path-params params)` | The URL a stream opens. |
| `(bangmod.http-api.sse/response-action status content-type reason)` | `:open`, `:reload-token`, `:session-over` or `:backoff`. |
| `(bangmod.http-api.retry/token-stale-401? result)` | Does this `raw-execute` result trigger a token refresh? |
| `(bangmod.http-api.retry/session-over-401? result)` | Is it any other 401? |
| `(bangmod.http-api.retry/reload-before-reopen? reason)` | True only for `"token-stale"`. |
| `(bangmod.http-api.auth/bearer-injector request token)` | The default token injector: the request with `Authorization: Bearer <token>` added. |

## Task files

| Task | File |
| --- | --- |
| Declare endpoints, send params, upload a file | [endpoints.md](endpoints.md) |
| Show an HTTP response, retry, refresh, search, several IDs | [http-view.md](http-view.md) |
| Send a command and read its result | [commands.md](commands.md) |
| Show live updates, signal-only streams, streams outside a component | [sse-view.md](sse-view.md) |
| The server side of a stream, reconnects, event IDs | [sse-server.md](sse-server.md) |
| Token hooks and 401 | [auth.md](auth.md) |
| Read endpoint state without sending a request | [shared-state.md](shared-state.md) |
| A symptom or an error message | [troubleshooting.md](troubleshooting.md) |
