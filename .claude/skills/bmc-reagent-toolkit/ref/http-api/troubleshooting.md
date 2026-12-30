# http-api troubleshooting

Aliases: `http` = `bangmod.http-api.core`, `a` = `clojure.core.async`, `r` = `reagent.core`.

Find the symptom or the error text, apply the fix, and open the file in the last column for the
complete rule. Error texts are quoted as thrown, with `projects` and `detail` standing for the
API and endpoint names.

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| `Endpoint not found: detail in API: projects` | The name is misspelled, or the namespace with the `http/defapi` is not loaded. Require it from the startup namespace. | [endpoints.md](endpoints.md) |
| `["unrecognized request format: " nil]` | A POST, PUT, PATCH or DELETE endpoint has no `:request-format`. Add `:request-format :json`, also for a DELETE with no body, or pass `:body`. | [endpoints.md](endpoints.md) |
| `:_options is a reserved name and cannot be used as an endpoint` | Rename the endpoint. | [endpoints.md](endpoints.md) |
| `projects/changes is an SSE endpoint — open it with execute; raw-execute is for requests` | `raw-execute` was called on an `:sse` endpoint. Use `execute` in a view or `subscribe` outside one. | [sse-view.md](sse-view.md) |
| `projects/detail is not an SSE endpoint — use execute, not subscribe` | `subscribe` was called on an HTTP endpoint. Use `execute`, or declare `:method :sse`. | [sse-view.md](sse-view.md) |
| `No reaction for projects/detail — was it declared with defapi?` | `get-data-reaction` on an undeclared endpoint. Load the namespace with the `defapi` first. | [shared-state.md](shared-state.md) |
| `No protocol method ReadPort.take! defined for type reagent.ratom/Reaction` | `a/take!` or `a/<!` on what `execute` returned. Only `raw-execute` returns a channel. | [commands.md](commands.md) |
| `Cannot find module 'xmlhttprequest'` in a Node test | `bangmod.http-api.core` was loaded under Node. Run `npm install --save-dev xmlhttprequest`. | [../app/testing.md](../app/testing.md) |
| Requests repeat without end, or the view never leaves loading | `execute` is in the render body. Move it into an `r/with-let` binding. | [http-view.md](http-view.md) |
| An HTTP view loads forever after a 204 or a failure | It tests `:data`. Test `(nil? @result)`. | [http-view.md](http-view.md) |
| An SSE view shows nothing, not even loading | It tests `(nil? @stream)`, and a handle is never nil. Test `(zero? (:message-count @stream))`. | [sse-view.md](sse-view.md) |
| The old ID's data stays after navigation | `with-let` does not rerun for new arguments. Key the owner: `^{:key id} [view id]`. | [http-view.md](http-view.md) |
| Two cards show the same record | Both read one HTTP endpoint, and every reaction follows the latest request to it. Give each card its own `raw-execute` result. | [http-view.md](http-view.md) |
| A view changes when another screen loads something | Both use one endpoint name. Declare a second name for the same `:uri`. | [endpoints.md](endpoints.md) |
| A list does not change after a create, rename or delete | A command updates only its own endpoint. Call `execute` on the read again after the command succeeds. | [commands.md](commands.md) |
| A successful POST is reported as a failure | The body is empty and `:response-format` is `:json`. Answer 204 or use `:response-format :text`. | [commands.md](commands.md) |
| The error message is nil | The code reads `:error` on a channel result or `:data` on a reaction. A channel has the failure in `:data`, a reaction in `:error`. | [commands.md](commands.md) |
| The URL contains a literal `:id` | The path param is missing from `:path-params`. That is not an error. | [endpoints.md](endpoints.md) |
| The server gets the body `null`, or `x=null` in a query | A `:json` write has no `:params`, or a GET param is nil. Pass `{}`, use `:request-format :raw` for an empty body, or remove nil entries. | [endpoints.md](endpoints.md) |
| A stream's query contains `[1 2]` or `:open` | SSE sends each param in its printed form. Give strings, numbers or booleans. | [endpoints.md](endpoints.md) |
| A removed endpoint still works in development | Hot reload keeps removed endpoints. Reload the page. | [endpoints.md](endpoints.md) |
| Open connections pile up | `unsubscribe!` is missing from `finally`, the stream is opened in the render body, or a "retry" button calls `execute` on an `:sse` endpoint again. | [sse-view.md](sse-view.md) |
| Frames are sent but `:message-count` stays 0 | The event name is not in `:events`, the event has no `data:` line, or no blank line ends it. | [sse-server.md](sse-server.md) |
| `:error` is `"HTTP 200"` | The answer's `Content-Type` is not `text/event-stream`. | [sse-server.md](sse-server.md) |
| A live view shows old data after a reconnect, with `:connected?` true | The server does not send a snapshot on every connection. | [sse-server.md](sse-server.md) |
| A stream keeps reconnecting after a 404 | Only `"unauthorized"` is final. Close the stream with `unsubscribe!`. | [sse-view.md](sse-view.md) |
| Requests never answer after a 401 | The stale handler threw, its channel never delivers or closes, the refresh endpoint itself answers `token-stale`, or the unauthorized handler threw. | [auth.md](auth.md) |
| A stream reconnects forever on 401 `token-stale` and shows no error | No stale handler is set. | [auth.md](auth.md) |
| Every 401 ends the session, also a `token-stale` one | The endpoint has `:response-format :text` or `:raw`, so the reason is not parsed. | [auth.md](auth.md) |
| A wrong password runs the session-over code | The unauthorized handler runs for every other 401, a rejected login included. | [auth.md](auth.md) |
| A view shows the previous user's data after a login | The view stayed mounted, or it reads shared state. Remount a mounted view with a key that holds the user. No remount clears shared state: render what `execute` returned, or leave with a full page load on logout. | [../app/session.md](../app/session.md) |
| A stream opens and closes in a loop | Its owner is mounted only while the shared value is empty. | [shared-state.md](shared-state.md) |
| A reaction shows an earlier answer when it mounts, or `(nil? @stream)` is true | The project uses a version before 0.9.0. | [../app/upgrading.md](../app/upgrading.md) |
