# graphql-api troubleshooting

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Find the symptom or the error text, apply the fix, and open the file in the last column for the
complete rule. Error texts are quoted as thrown, with `work` and `projects` standing for the API and
the query.

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| `Query not found: projects in API: work`, also `Mutation` or `Subscription` | The name is misspelled, it is declared under another type, or `make-api` has not run yet. Call it at startup, before the first render. | [spec.md](spec.md) |
| `No protocol method IDeref.-deref defined for type null` in a view | `get-data-reaction` returned nil, because the name is not declared or `make-api` has not run yet. | [spec.md](spec.md) |
| `… has :fn-args. Only the query itself can take arguments.` | A field below the top has arguments. Move them to the query, or declare another query. | [spec.md](spec.md) |
| `… has :alias-of. Only the query itself can have an alias.` | The alias is on a field. Put it on the query. | [spec.md](spec.md) |
| `… has an odd number of items in :fn-args` | An argument has no type. | [spec.md](spec.md) |
| `Query spec must be a collection` | A bare keyword stands where a vector belongs. Write `[:version]`, and fields as `[:_props :id]`. | [spec.md](spec.md) |
| `… is not a valid HTTP header field name` | A header name in `:impl` is a keyword. Use a string. | [spec.md](spec.md) |
| The server reports a syntax error | A name in the spec has a hyphen. Use the server's camelCase name. | [spec.md](spec.md) |
| Requests go to the address of the page, and answers are its HTML | An event replaced app-db after `make-api`. Run it before, and keep `:re-graph`. | [spec.md](spec.md) |
| `(:data answer)` is nil, and the answer is a string | The server did not answer with `application/json`. Set the `Accept` header in `:impl`. | [spec.md](spec.md) |
| The websocket is never ready: `Sent non-empty 'Sec-WebSocket-Protocol' header but no response was received` | The server speaks only `graphql-transport-ws`. It must offer the older `graphql-ws` subprotocol. | [spec.md](spec.md) |
| Two websockets are open, or old ones stay after a hot reload | `make-api` ran twice for one name. Call it once, not in an after-load hook. | [spec.md](spec.md) |
| A subscription stays on "Loading…" without an error | The API has no `:ws`, the server pushes nothing when a subscription starts, `clear-cache!` or `clear-subscription!` ran while the view was on the page, or a view before it ended a **shared** subscription in its `finally`. With `:query-id`, `get-data-reaction` may lack the same `opts`. | [subscription.md](subscription.md) |
| `start` and `stop` messages go out without end, and the page is slow | Two components subscribe to one shared name in the render body, with different variables, or the variables differ on every render. Give each a `:query-id` and subscribe in `with-let`. | [subscription.md](subscription.md) |
| The view keeps showing the first ID | The bindings of `with-let` run once. Key the component, `^{:key id} [live-project id]`. The same holds for a query. | [subscription.md](subscription.md) |
| A view shows the record of another view | Both subscribe with the same `:query-id` and different variables. Put every variable except `:accessToken` into the id. | [subscription.md](subscription.md) |
| Two views show the same record although each passes a `:query-id` | The id is nil, so both use the shared slot. Write a vector, `[:project id]`. | [subscription.md](subscription.md) |
| A subscription goes on after its page is gone | `graphql-subscribe` with an id ran more often than `graphql-unsubscribe`: in the render body, in a handler, or without a `finally`. A shared one always goes on until `clear-subscription!`. | [subscription.md](subscription.md) |
| A request goes out on every render | `graphql-query` is in the render body. Move it into a `with-let` binding. | [query.md](query.md) |
| A page shows another record for a moment, or for good | It reads the shared slot of a query with variables. Read the channel of its own call. | [query.md](query.md) |
| A form or button stays busy for good | The channel never delivered: the websocket dropped, or HTTP has no `:timeout`. Wait with `a/alts!` and a timeout. | [mutation.md](mutation.md) |
| A failed or lost mutation is reported as a success | The code tests `:errors` on nil after a timeout, or the server reports failures inside `:data`. | [mutation.md](mutation.md) |
| A dialog shows the result of the previous attempt | It reads the slot of the mutation. Use the channel. | [mutation.md](mutation.md) |
| A list does not change after a mutation | A mutation updates no query. Call `graphql-query` for the list again. | [mutation.md](mutation.md) |
| Pages flash to "Loading…" when the token is refreshed | The pages mount anew during the refresh, and the token is in their `:query-id` or there is no auth provider. | [auth.md](auth.md) |
| The server ends a subscription because the token expired | `auth-changed!` is not called after a refresh, there is no auth provider, it returns no `:user-id`, or the variable is not named `:accessToken`. | [auth.md](auth.md) |
| The next user sees data of the one before | Sign-out left slots or the websocket as they were. Load a page, or follow the three steps. | [auth.md](auth.md) |
| Live data of the next user is gone after a reconnect | They signed in while pages of the user before were mounted. Run `sign-out!` in between. | [auth.md](auth.md) |
| A subscription goes out with a nil token after sign-out | A signed-in page is still mounted. Change the session first, and render none of those pages without one. | [auth.md](auth.md) |
| The connection closes after about a minute without traffic | A proxy closes quiet connections. Lower `:ping-interval-seconds`. | [connection.md](connection.md) |
| `last-close-reaction` is nil although the websocket is down | No connection was ever open. Test `ws-ready-reaction`. | [connection.md](connection.md) |
| The status turns to "Connecting…" although live data arrives | `reconnect!` ran during an attempt and opened a second websocket, which then closed. Leave several seconds between calls. | [connection.md](connection.md) |

## Rules

- Look at the websocket in the network tab first. Every `start` needs a `stop` with its id once the
  page is gone, and an idle page sends no `start`.
- Do not repair a symptom with a second atom, a timer or `clear-subscription!` in a component. The
  file in the last column has the pattern that avoids it.
