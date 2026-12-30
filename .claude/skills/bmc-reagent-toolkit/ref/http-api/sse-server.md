# What the SSE server must send

Aliases: `http` = `bangmod.http-api.core`.

For writing or checking the server side of an `:sse` endpoint and for debugging reconnects: what
the client sends, what it accepts and what it does when a connection ends. The view that renders
the stream is in [sse-view.md](sse-view.md).

```clojure
(http/defapi :projects {:base-url "/api"}
  {:changes {:method :sse :uri "/projects/:id/events"}})
```

`(http/execute :projects :changes {:path-params {:id 42} :params {:since 10}})` sends this.

```text
GET /api/projects/42/events?since=10
Accept: text/event-stream
Authorization: Bearer <token>     only when the token provider returns a token
Last-Event-ID: 17                 only on a reconnect, with the last nonempty id received
```

The client accepts this answer. Every event ends with a blank line.

```text
HTTP/1.1 200 OK
Content-Type: text/event-stream

retry: 5000

id: 17
event: changed
data: {"name":"Atlas"}

: heartbeat

event: reconnect
data: {"reason":"token-stale"}

```

## Rules for the server

- Answer with status 200 and a `Content-Type` that starts with `text/event-stream`. Any other
  status, a 204 included, or another content type is an error to the client: `"HTTP <status>"`.
- An event is delivered at its blank line. An event without a `data:` line delivers nothing. An
  event that is still open when the connection ends is discarded.
- Lines may end with LF, CRLF or CR. Several `data:` lines are joined with a newline. A line that
  starts with `:` is a comment. Use comments as heartbeats: they change nothing on the client.
- Unnamed events and `event: message` always arrive. `event: changed` arrives by default. **Any
  other name arrives only if the view lists it in `:events`**, and is otherwise dropped without a
  trace. `event: reconnect` is reserved, see the table.
- `data` is parsed as JSON with keyword keys. Data that does not parse arrives as the raw string.
- Each frame replaces `:data`, so a list view needs the whole list in every frame.
- **Rendering `(:data @stream)` as the current state relies on the server sending the current
  snapshot as the first frame of every connection**, reconnects included. Confirm that it does.
  Without it the view keeps the old `:data` after a gap while `:connected?` is true and `:error`
  is nil. Start listening for changes before reading that state, or an update can be missed.
- Event IDs alone do not guarantee complete data. On a reconnect the same handle sends the last
  nonempty `id:` as `Last-Event-ID`, and nothing tells the client whether the server used it. An
  empty `id:` clears it. IDs help only if the server really replays what was missed **and** the
  consumer processes the replay as the contract requires. `:data` holds only the last replayed
  frame, which is enough for snapshots. For deltas every frame counts, in order, and only
  `:on-message` sees them all.
- If the server offers neither snapshots nor replay, use a stream that only signals a change and
  refresh an HTTP read from it. That recipe is in [sse-view.md](sse-view.md).
- The token travels in a request header. It is in the URL only if the app's own token injector
  puts it into `:params`. Cross-origin, CORS must allow the `Authorization` and `Last-Event-ID`
  request headers. Cookies go cross-origin only when the endpoint has `:with-credentials true`.
  The hooks are in [auth.md](auth.md).

## What the client does

| What happens | Handle state | Callback | Then |
| --- | --- | --- | --- |
| 200 with `text/event-stream` | `:connected? true`, `:error nil` | `:on-open` | Reads frames. The backoff starts over. |
| Other status, or another content type | `:connected? false`, `:error "HTTP <status>"` | `:on-error` | Reopens on the backoff. |
| Network loss, or the server ends the stream | `:connected? false`, `:error "connection lost"` | `:on-error` | Reopens on the backoff. |
| `event: reconnect` with a `data:` line | Unchanged | None | Reopens on the backoff. For `{"reason":"token-stale"}` it refreshes the token first. |
| 401 whose JSON body has `"reason": "token-stale"` | Unchanged | None | Refreshes the token, then reopens on the backoff. |
| Any other 401 | `:connected? false`, `:error "unauthorized"` | `:on-error`, then the unauthorized handler | Never reopens. |

- The backoff waits 1 s, 2 s, 4 s, 8 s, 16 s and from then on 30 s. A successful open starts it
  over, so a healthy stream that drops reopens after 1 s.
- The server's latest valid `retry:` value, digits only, in milliseconds, is a minimum for every
  wait. It can exceed 30 s. It never shortens the backoff.
- Only `"unauthorized"` is final. After every other error, a 404 included, the client keeps
  reopening until the view calls `http/unsubscribe!`.
- `:data` and `:message-count` survive every reconnect. A reconnect does not clear the view.
- Every open reads the token again, so a reopen after a refresh carries the new token.

## Test the contract without a browser

These pure functions run under Node. Treat every other internal namespace as private. Setup is in
[../app/testing.md](../app/testing.md).

| Call | Result |
| --- | --- |
| `(bangmod.http-api.sse/stream-url base-url uri path-params params)` | The URL a stream opens. |
| `(bangmod.http-api.sse/response-action status content-type reason)` | `:open`, `:reload-token`, `:session-over` or `:backoff`. |
| `(bangmod.http-api.retry/reload-before-reopen? reason)` | True only for `"token-stale"`. |
