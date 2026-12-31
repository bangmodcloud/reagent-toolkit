# graphql-api: every call and what it returns

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Reference for every public call of `bangmod.graphql-api.core`. It holds no recipes, so for working
code open the task file named in the last table.

## Choose the call

| Requirement | Use |
| --- | --- |
| An answer that the whole app shares | `graphql-query` in `with-let`, then deref `get-data-reaction` |
| The answer of this one call | Take once from the channel of `graphql-query` or `graphql-mutate` |
| Live data | `graphql-subscribe` with `:query-id` in `with-let`, `graphql-unsubscribe` in its `finally` |
| Live data that exists once and that many views read | `graphql-subscribe` without `:query-id`, in one view near the root |
| One answer for each record, read in several places | `graphql-query` with `:query-id`, then `get-data-reaction` with the same |
| Read an answer without sending anything | `get-data-reaction` |

## Calls

`api` and `q` are keywords. `type` is `:query`, `:mutation` or `:subscription`. `opts` and
`variables` are optional maps. **`opts` comes first**, and `{:query-id id}` is its only option.

| Call | What it does and returns |
| --- | --- |
| `(graphql-api/make-api api options spec)` | Declares the API and opens its websocket, if it has `:ws`. Call it once at startup and ignore what it returns. |
| `(graphql-api/graphql-query opts api q variables)` | Sends the query, on every call. Returns a channel that delivers one answer and never closes. The slot gets the answer too. |
| `(graphql-api/graphql-mutate opts api q variables)` | The same for a mutation. |
| `(graphql-api/graphql-subscribe opts api q variables)` | Starts the subscription. Sends nothing for equal variables, else replaces it and empties the slot. With an id it adds a caller. Ignore what it returns. |
| `(graphql-api/graphql-unsubscribe opts api q)` | With an id: removes a caller, and the last one ends the subscription and removes the slot. Without: ends it for everyone, and the slot keeps the last push. |
| `(graphql-api/get-data-reaction opts api type q)` | Returns a reaction of the slot, or nil for a name that is not declared. Sends nothing. |
| `(graphql-api/resubscribe! opts api q)` | Ends and starts it with the same variables. The slot keeps its value meanwhile. |
| `(graphql-api/subscribed-variables opts api q)` | Returns the variables it runs with, or nil. nil too while the websocket is down. |
| `(graphql-api/on-next-push! opts api q timeout-ms f)` | Calls `(f push)` once for the next push, or `(f nil)`. Returns nil. |
| `(graphql-api/clear-subscription! opts api q)` | Ends it, empties the slot and forgets the variables. With an id it forgets the callers too, so use it for shared slots. |
| `(graphql-api/clear-cache!)` | Empties every slot of every API. Subscriptions keep running. |
| `(graphql-api/set-auth-provider! f)` | `f` is `(fn [] {:token … :user-id …})`. nil removes it. Returns nil. |
| `(graphql-api/auth-changed!)` | Sends running subscriptions again with the new token. Returns nil. |
| `(graphql-api/ws-ready-reaction api)` | Reaction of `true`, `false` or `nil`. |
| `(graphql-api/last-close-reaction api)` | Reaction of `{:code … :reason …}` or nil. |
| `(graphql-api/online-reaction)` | Reaction of `true` or `false`. |
| `(graphql-api/reconnect! api)` | Connects now if the websocket is not ready. |
| `graphql-api/disabled-auto-reconnect-timeout-ms` | Value for `:reconnect-timeout` that turns off the library's own reconnects. |
| `(graphql-api/start-ping api)` | Starts the pings, or starts them anew. |
| `(graphql-api/stop-ping api)` | Stops them. Returns nil. |
| `(graphql-api/ping-now api)` | Sends one ping. |
| `(graphql-api/init)` | Mirrors every slot into app-db, at `[:_graphql-api :data api type q]`, or `[:_graphql-api :by-id api type q id]` with an id. Optional, call once at startup. |

The options of `make-api` and the form of a spec are in [spec.md](spec.md).

## What throws

All of these throw at the call.

| Message | Thrown by | Cause |
| --- | --- | --- |
| `Query not found: <q> in API: <api>` | `graphql-query` | The spec has no such query, or `make-api` has not run. |
| `Mutation not found: <q> in API: <api>` | `graphql-mutate` | The same for a mutation. |
| `Subscription not found: <q> in API: <api>` | `graphql-subscribe` | The same for a subscription. |
| `graphql-api: the field <f> of the query <q> has :fn-args. Only the query itself can take arguments.` | `make-api` | `:fn-args` below the top of a query. |
| `graphql-api: the field <f> of the query <q> has :alias-of. Only the query itself can have an alias.` | `make-api` | `:alias-of` below the top. |
| `graphql-api: the query <q> has an odd number of items in :fn-args, […]. Each argument is a name followed by its type.` | `make-api` | A type is missing. |
| `Query spec must be a collection` | `make-api` | A query or field is a bare keyword. Write `[:version]`, or list fields after `:_props`. |

No other call throws for a name that is not declared. `get-data-reaction` returns nil, and the
rest does nothing.

## What a slot holds

Without `opts`, with `{}` or with a nil id there is one shared slot for each `[api type q]`, whatever
the variables and whoever is signed in. `{:query-id id}` is a slot of its own beside it.

| | Query or mutation | Subscription |
| --- | --- | --- |
| Before the first answer | nil | nil |
| Written by | Every answer, in the order of **arrival** | Every push of the current subscription |
| Emptied by | `clear-cache!` | `clear-cache!`, `clear-subscription!`, other variables, a reconnect after a change of user |
| Removed with an id | Only by `clear-cache!`, never by an unmount | With its last caller |
| Other variables | The old answer stays until the next one arrives | nil until the first push |
| A late answer of an older call | Overwrites the slot | Dropped |
| Lost connection | An answer on its way over the websocket never arrives | Keeps its value, starts again by itself |
| After an error | `{:errors …}` replaces the last good answer | The same |

An answer is `{:data {q …}}`, `{:errors …}` or both. The shapes are in [query.md](query.md).

## Rules

- **Use the same `opts` in every call about one slot.** `{:query-id [:project 1]}` and
  `{:query-id [:project "1"]}` are two slots.
- An id belongs to one `api` and `q`. The same id under another name is another slot.
- **`graphql-subscribe` with an id and `graphql-unsubscribe` come in pairs**, one of each for every
  mount.
- **Ids of queries and mutations pile up**, one slot for each, until `clear-cache!`. Do not make ids
  from a search text.

## Where to read more

| Topic | File |
| --- | --- |
| Declare an API, options, server requirements | [spec.md](spec.md) |
| Show an answer | [query.md](query.md) |
| Write, and forms | [mutation.md](mutation.md) |
| Live data | [subscription.md](subscription.md) |
| Tokens and sign-out | [auth.md](auth.md) |
| Status, reconnects, pings | [connection.md](connection.md) |
| Error texts and symptoms | [troubleshooting.md](troubleshooting.md) |
