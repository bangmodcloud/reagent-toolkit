# graphql-api: every call and what it returns

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Reference for every public call of `bangmod.graphql-api.core`. It holds no recipes, so for working
code open the task file named in the last table.

## Choose the call

| Requirement | Use |
| --- | --- |
| A view that shows a query or live data | `execute` in `with-let`, `unsubscribe!` in its `finally` |
| Refresh that view, or ask for something else | `execute` with the handle |
| The result of one action, such as a mutation | Take once from the channel of `raw-execute` |
| Live data that no component owns | `subscribe`, and keep the handle |
| One answer that views far apart read | The calls by name below |

## Calls

`api` and `q` are keywords, and `opts` is an optional map.

| Call | What it does and returns |
| --- | --- |
| `(graphql-api/defapi api options spec)` | Declares the API. Opens nothing until the first use. Returns nil. |
| `(graphql-api/execute api q opts)` | Sends a query or a mutation, or starts a subscription. Returns a new handle to deref. |
| `(graphql-api/execute handle opts)` | The same call again. `opts` replaces what it names, the rest stays. Returns the handle. Does nothing after `unsubscribe!`. |
| `(graphql-api/raw-execute api q opts)` | Sends a query or a mutation. Returns a channel that always delivers one result and never closes. |
| `(graphql-api/subscribe api q opts)` | `execute` for subscriptions only. |
| `(graphql-api/unsubscribe! handle)` | Ends the subscription of this handle, for good. Nothing for a query, for nil or the second time. Returns nil. |
| `(graphql-api/clear-cache!)` | Empties every handle and every answer by name, of every API. Subscriptions keep running. |
| `(graphql-api/set-auth-provider! f)` | `f` is `(fn [] {:token … :user-id …})`. nil removes it. Returns nil. |
| `(graphql-api/auth-changed!)` | Sends running subscriptions again with the new token. Returns nil. |
| `(graphql-api/ws-ready-reaction api)` | Reaction of `true`, `false` or `nil`. |
| `(graphql-api/last-close-reaction api)` | Reaction of `{:code … :reason …}` or nil. |
| `(graphql-api/online-reaction)` | Reaction of `true` or `false`. |
| `(graphql-api/reconnect! api)` | Connects now if the websocket is not ready. |
| `graphql-api/disabled-auto-reconnect-timeout-ms` | Value for `:reconnect-timeout` that turns off the library's own reconnects. |
| `(graphql-api/start-ping api)`, `(graphql-api/stop-ping api)`, `(graphql-api/ping-now api)` | Start the pings anew, stop them, send one. |
| `(graphql-api/init)` | Mirrors the answers by name into app-db, at `[:_graphql-api :data api type q]`, or `[:_graphql-api :by-id api type q id]`. Handles are not mirrored. Optional, call once at startup. |

| Option in `opts` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:params` | For arguments the server requires | | Map from argument name to value. |
| `:on-message` | No | | `(fn [data])` for each push with data. Subscriptions only. |
| `:on-error` | No | | `(fn [error])` for the `:error` map of a push. Subscriptions only. |
| `:type` | When the spec has the name under several types | | `:query`, `:mutation` or `:subscription`. |

The options of `defapi` and the form of a spec are in [spec.md](spec.md).

## Calls by name

Here `opts` is `{:query-id id}` and **comes first**, and `variables` is a map that comes last. Both are
optional. `type` is `:query`, `:mutation` or `:subscription`.

| Call | What it does and returns |
| --- | --- |
| `(graphql-api/make-api api options spec)` | `defapi` that opens the websocket at once. A second call opens another one. |
| `(graphql-api/graphql-query opts api q variables)` | Sends the query. Returns a channel with the server's answer, which may never come. |
| `(graphql-api/graphql-mutate opts api q variables)` | The same for a mutation. |
| `(graphql-api/graphql-subscribe opts api q variables)` | Starts the subscription. Sends nothing for equal variables, else replaces it and empties the answer. With an id it adds a caller. |
| `(graphql-api/graphql-unsubscribe opts api q)` | With an id: removes a caller, and the last one ends the subscription and removes the answer. Without: ends it for everyone, and the answer stays. |
| `(graphql-api/get-data-reaction opts api type q)` | Returns a reaction of the answer, or nil for a name that is not declared. Sends nothing. |
| `(graphql-api/resubscribe! opts api q)` | Ends and starts it with the same variables. The answer stays meanwhile. |
| `(graphql-api/subscribed-variables opts api q)` | Returns the variables it runs with, or nil. nil too while the websocket is down. |
| `(graphql-api/on-next-push! opts api q timeout-ms f)` | Calls `(f push)` once for the next push, or `(f nil)`. Returns nil. |
| `(graphql-api/clear-subscription! opts api q)` | Ends it, empties the answer and forgets the variables. With an id it forgets the callers too. |

## What throws

All of these throw at the call.

| Message | Thrown by | Cause |
| --- | --- | --- |
| `Query, mutation or subscription not found: <q> in API: <api>` | `execute` | The spec has no such name, or the namespace with `defapi` is not loaded. |
| `Query or mutation not found: <q> in API: <api>` | `raw-execute` | The same. |
| `Query not found: …`, `Mutation not found: …`, `Subscription not found: …` | `graphql-query`, `graphql-mutate`, `graphql-subscribe` and `subscribe` | The same for one type. |
| `<q> in API: <api> is declared as a query and subscription. Pass {:type :query} …` | `execute`, `raw-execute` | Two types have the name. Pass `:type`, or rename one with `:alias-of`. |
| `<q> in API: <api> is a subscription, not a query or mutation. Use execute for it.` | `raw-execute` | The wrong call. `subscribe` has the same for a query. |
| `<q> in API: <api> is a subscription, and the API has no websocket. …` | `execute`, `subscribe` | No `:ws` in the options. |
| `graphql-api: the field <f> of the query <q> has :fn-args. …` | `defapi`, `make-api` | An option below the top of a query. The same for `:alias-of` and `:timeout`. |
| `graphql-api: the query <q> has an odd number of items in :fn-args, […]. …` | `defapi`, `make-api` | A type is missing. |
| `Query spec must be a collection` | `defapi`, `make-api` | A query or field is a bare keyword. Write `[:version]`, or list fields after `:_props`. |

## Where to read more

| Topic | File |
| --- | --- |
| Declare an API, options, server requirements | [spec.md](spec.md) |
| Show an answer, what a handle holds | [query.md](query.md) |
| Write, and forms | [mutation.md](mutation.md) |
| Live data | [subscription.md](subscription.md) |
| Tokens and sign-out | [auth.md](auth.md) |
| Answers by name, `:query-id` | [by-name.md](by-name.md) |
| Status, reconnects, pings | [connection.md](connection.md) |
| Error texts and symptoms | [troubleshooting.md](troubleshooting.md) |
