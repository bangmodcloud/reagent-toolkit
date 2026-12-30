# Router API

Aliases: `router` = `bangmod.router.core`, `views` = `bangmod.router.views`.

Every public call and reaction of the router, what each returns and what throws. Use it to look
up a call. The task files next to this one show each call in a complete example.

| Call | Returns | Notes |
| --- | --- | --- |
| `(router/register-routes table)` | The vector of all compiled tables | Adds one table. Throws on a malformed table or a repeated handler name. |
| `(router/start! {:default-component c})` | nil | Matches the current URL and starts listening. Browser only. Call it once. |
| `[views/matched-route-panel]` | The matched page, as `[page]` | A component. Mount it after `start!`. |
| `(router/url-for handler :param value … {:query m})` | A path string | `""` for an unknown handler. Throws on a missing or unfit path param. |
| `(router/navigate! handler-or-path)` | nil | Pushes a URL. One argument. Browser only. |
| `(router/match-path path)` | `{:handler kw :route-params {…} :query-params {…}}`, or nil | Reads the registered tables. No browser, no `start!`, no state change. |
| `(router/registration-report)` | A map of five vectors | Handler names in the tables against names with a component. |
| `@router/atom-matched-route` | The handler keyword | `:default` when no route matches. |
| `@router/atom-params` | The path params | `{}` when there are none. |
| `@router/atom-query-params` | The query params | `{}` when there are none. Values are strings. |

The public namespaces are `bangmod.router.core` and `bangmod.router.views`. bidi matches the paths
and pushy drives the browser history. There is no guard or redirect hook. Decide in a component
which page to show, as [../app/startup.md](../app/startup.md) does for a login.

## `register-routes`

Each call adds one table. Tables are matched in the order they were registered.

```text
table   = [pattern matched]
matched = [handler-keyword component]     a leaf: the page for this path
        | {pattern matched ...}           branches with no order
        | [[pattern matched] ...]         branches tried in order
```

`pattern` is a string, or a vector of strings and param segments such as
`["/projects/" [long :id]]`. A match is exact. The rules for each segment are in
[route-tables.md](route-tables.md).

| Segment | Matches | Value |
| --- | --- | --- |
| `:id` | `[A-Za-z0-9-_.]+` only | String |
| `[long :id]` | `-?\d{1,19}` | Number |
| `[#"\d+" :id]` | The regex | String |
| `[#"[^/]+" :id]` | Anything but a slash | String, decoded except for the escapes of `% / ? # & = + : ; , @ $` |
| `[bidi.bidi/uuid :id]` | A UUID | `cljs.core/UUID` |
| `[keyword :tab]` | A letter, then letters, digits and `* + ! - _ ? .` | Keyword |

`register-routes` throws an `ex-info` with one of these messages:

| Message | When |
| --- | --- |
| `A route must be a [pattern matched] pair, got: …` | The table, or an entry in a vector of pairs, is not a 2-element vector or starts with a keyword. |
| `A route leaf must be [handler-keyword component], got: …` | A leaf has one element or more than two. |
| `Unsupported route table shape: … — a leaf must be [handler-keyword component]; a table must be a map or a vector of [pattern matched] pairs` | `matched` is a bare keyword, nil, a function or anything else. |
| `Duplicate route registration for :name — the later one silently replaces the earlier. Registered so far: […]` | A handler name is registered again in a development build (`goog.DEBUG`). A release build logs the message with `console.error` and the later component replaces the earlier one. |

A table that throws is not stored. Leaves compiled before the error stay registered, so
registering the corrected table throws the duplicate error until the page reloads.

## `start!` and `matched-route-panel`

`(router/start! options)` takes one map. Pass `{}` for no options.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:default-component` | No | A `div` with the text "No component found for this route." | A component of no arguments. The panel renders it when no route matches. |

- `start!` installs the fallback, starts the app-db mirror, matches the current URL and then
  listens for Back, Forward, `navigate!` and link clicks. A table registered later is used from
  the next navigation.
- Under Node `start!` throws `No protocol method IHistory.start! defined for type null`.
- `[views/matched-route-panel]` renders `[page]` for the current handler, so a page gets **no
  arguments**. If it renders before `start!` has run, it throws
  `No method in multimethod 'bangmod.router.internal/routed-component'` for the dispatch value
  `:__default`.

## `url-for`

Returns the path from the first registered table that knows `handler`.

- An unknown handler gives `""`, or only the query string such as `"?tab=logs"`. It does not
  throw.
- A path param that is missing, nil or `false` throws. For a plain `:id` the message is
  `Cannot form URI without a value given for :id parameter`, and for a typed segment
  `No parameter found in params for key :id`.
- A value that a typed segment rejects throws
  `Parameter value of abc (key :id) is not compatible with the route pattern …`.
  `[long :id]` takes a number or a numeric string, a regex segment what the regex matches,
  `[bidi.bidi/uuid :id]` a UUID object and `[keyword :k]` a keyword.
- Path param strings are written as given, unencoded, and a plain `:id` is not checked. Extra
  params are ignored.
- `:query` values pass through `str` and are percent-encoded. Keys are sorted. `{:query nil}`
  adds nothing, `{:query {}}` adds a bare `?`, a nil value gives `k=` and a keyword keeps its
  colon.

## `navigate!`

`(router/navigate! x)` pushes one history entry. `x` is a path string, or a handler keyword,
which becomes `(router/url-for x)`.

- A keyword works only for a route without params. One with params throws as `url-for` does. An
  unknown keyword does not throw: the fallback shows and the address stays as it was.
- It takes one argument. Further arguments are dropped with only a compile warning.
- The current URL is not pushed again. There is no replace.
- Under Node it throws `No protocol method IHistory.set-token! defined for type null`.

## `match-path`

`path` is a path with an optional query string, as the browser's location holds it.

- A match has exactly three keys. Both maps are `{}` when empty. `:route-params` values have the
  type of their pattern, `:query-params` values are strings.
- No match gives nil, also when the path has a query string.
- It is the match that navigation makes. When two registered tables match one path, the table
  registered first wins.
- A `%` that is not part of an escape throws `URIError`.

## `registration-report`

| Key | What it lists |
| --- | --- |
| `:routed` | Distinct handler names in the stored tables. |
| `:registered` | Names given a component, in registration order, repeats included. |
| `:duplicates` | Names registered more than once. Only a release build records them. |
| `:orphan-routes` | Names in a stored table that have no component. The panel shows the fallback for them. |
| `:orphan-registrations` | Names with a component whose table was not stored. |

It compares names only. It does not find two names that claim one URL.

## Reactions and app-db

- Deref the three reactions in render. Before `start!`, `@router/atom-matched-route` is
  `:__default` and both maps are `{}`.
- `start!` mirrors state to app-db at `[:_router :matched-route]` and `[:_router :app-routes]`,
  through the events `:_router_set-matched-route` and `:_router_set-app-routes`. The stored match
  is raw: `:route-params` can be missing and `:handler` is missing when nothing matches. It
  changes one re-frame event later than the reactions. Prefer the reactions.
