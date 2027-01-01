# graphql-api troubleshooting

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Find the symptom or the error text, apply the fix, and open the file in the last column for the
complete rule. Error texts are quoted as thrown, with `work` and `projects` standing for the API and
the query.

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| `Query, mutation or subscription not found: projects in API: work`, and similar | The name is misspelled, it is declared under another type, or the namespace with `defapi` is not loaded. Require it from the startup namespace. | [spec.md](spec.md) |
| `… is a subscription, and the API has no websocket.` | Add `:ws` to the options of `defapi`. | [spec.md](spec.md) |
| `… has :fn-args. Only the query itself can take arguments.`, also `:alias-of` and `:timeout` | The option is on a field below the top. Move it to the query, or declare another query. | [spec.md](spec.md) |
| `… has an odd number of items in :fn-args` | An argument has no type. | [spec.md](spec.md) |
| `Query spec must be a collection` | A bare keyword stands where a vector belongs. Write `[:version]`, and fields as `[:_props :id]`. | [spec.md](spec.md) |
| `… is not a valid HTTP header field name` | A header name in `:impl` is a keyword. Use a string. | [spec.md](spec.md) |
| The server reports a syntax error, or closes the websocket with the code 4500 | A name in the spec has a hyphen. Use the server's camelCase name. | [spec.md](spec.md) |
| `The server did not send a GraphQL answer.` | The answer is not `application/json`: set the `Accept` header in `:impl`. Or an event replaced app-db, and requests go to the address of the page: run it before the first call, and keep `:re-graph`. | [spec.md](spec.md) |
| `The server did not answer in time.` | The status is -1. Nothing came within the `:timeout` of the spec, or the websocket dropped meanwhile. A mutation may have been done. | [mutation.md](mutation.md) |
| The websocket is never ready: `Sent non-empty 'Sec-WebSocket-Protocol' header but no response was received`, or it closes at once with the code 1002 | The API and the server use different protocols. Set `:sub-protocol` in `:ws` to the one of the server. It needs a version later than 0.11.1. | [spec.md](spec.md) |
| It closes with the code 4400, and `:sub-protocol` is set | The version is 0.11.1, which sends the older messages. Upgrade. | [upgrading.md](../app/upgrading.md) |
| It closes with the code 4403, again and again | The server refuses the connection. Check `:connection-init-payload`. | [spec.md](spec.md) |
| Two websockets are open, or old ones stay after a hot reload | `make-api` ran twice for one name. Use `defapi`. | [spec.md](spec.md) |
| A request goes out on every render, and the view stays on "Loading…" | `execute` is in the render body. Move it into a `with-let` binding. | [query.md](query.md) |
| Retry or a refresh sends a request, but the view does not change | `execute` got the names and made a new handle. Pass it the handle of the view. | [query.md](query.md) |
| The view keeps showing the first ID | The bindings of `with-let` run once. Key the component, `^{:key id} [project-info id]`. | [query.md](query.md) |
| A list does not change after a mutation | A mutation updates no query. Execute the handle of the list again. | [mutation.md](mutation.md) |
| A failed mutation is reported as a success | The code tests `:data`, or the server reports failures inside `:data`. Test `:success?` and those fields. | [mutation.md](mutation.md) |
| A subscription stays on "Loading…" without an error | The server pushes nothing when a subscription starts, the websocket is not ready, or `clear-cache!` ran while the view was on the page: execute its handle again. | [subscription.md](subscription.md) |
| A subscription goes on after its page is gone | `unsubscribe!` is missing in the `finally`, or `execute` ran in the render body. | [subscription.md](subscription.md) |
| `This subscription has ended, because its user has signed out or changed.` | The view stayed mounted while the user changed, and the websocket connected again. Put the user into the `:key` of the root. | [auth.md](auth.md) |
| The server ends a subscription because the token expired | `auth-changed!` is not called after a refresh, there is no auth provider, it returns no `:user-id`, or the argument is not named `:accessToken`. | [auth.md](auth.md) |
| The server gets no token, or an old one | There is no auth provider, `:accessToken` is missing in the spec, or `:params` has an old one. Calls by name add none. | [auth.md](auth.md) |
| The next user sees data of the one before | Sign-out left pages, answers by name or the websocket as they were. Load a page, or follow the steps. | [auth.md](auth.md) |
| The connection closes after about a minute without traffic | A proxy closes quiet connections. Lower `:ping-interval-seconds`. | [connection.md](connection.md) |
| `last-close-reaction` is nil although the websocket is down | No connection was ever open. Test `ws-ready-reaction`. | [connection.md](connection.md) |
| The status turns to "Connecting…" although live data arrives | `reconnect!` ran during an attempt and opened a second websocket, which then closed. Leave several seconds between calls. | [connection.md](connection.md) |

With the calls by name, `graphql-query`, `graphql-subscribe` and `get-data-reaction`, all in
[by-name.md](by-name.md):

| Symptom or error text | Cause and fix |
| --- | --- |
| `No protocol method IDeref.-deref defined for type null` in a view | `get-data-reaction` returned nil: the name is not declared, or the API is not declared yet. |
| `start` and `stop` messages go out without end, and the page is slow | Two components subscribe to one name in the render body, with different variables. Use `execute`. |
| A view shows the record of another view | They share one answer: no `:query-id`, a nil id, or an id that lacks a variable. |
| A page shows another record for a moment, or for good | It reads the answer of a query without an id, which is the one that arrived last. Use `execute`. |
| A subscription with an id never ends | `graphql-subscribe` ran more often than `graphql-unsubscribe`: in the render body, in a handler, or without a `finally`. |
| A subscription without an id is gone after a page change | The old page ended it in its `finally`. Leave it out. |
| A form or button stays busy for good | The channel of `graphql-query` or `graphql-mutate` never delivered. Use `raw-execute`. |
| Live data of the next user is gone after a reconnect | They signed in while pages of the user before were mounted. Sign out in between. |

## Rules

- Look at the websocket in the network tab first. Every `start` needs a `stop` with its id once the
  page is gone, and an idle page sends no `start`. With `"graphql-transport-ws"` the two are called
  `subscribe` and `complete`, in every file of this folder.
- Do not repair a symptom with a second atom, a timer or `clear-subscription!` in a component. The
  file in the last column has the pattern that avoids it.
