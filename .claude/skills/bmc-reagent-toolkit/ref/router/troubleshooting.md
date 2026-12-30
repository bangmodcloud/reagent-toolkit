# Router troubleshooting

Aliases: `router` = `bangmod.router.core`, `views` = `bangmod.router.views`.

Symptoms and error messages of the router, each with its cause, its fix and the file to read.
Search this file for the error text first.

## Error messages

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| `Duplicate route registration for :x — the later one silently replaces the earlier. Registered so far: […]` | A handler name was registered twice. Either two tables use one name, or `register-routes` ran again: at the top level of a reloaded namespace, in an `init!` that ran twice, or in two test namespaces. Rename, register once, then reload the page. It throws in development only. Production logs it and the later component wins. | [route-tables.md](route-tables.md), [startup.md](startup.md) |
| `A route must be a [pattern matched] pair, got: …` | `register-routes` got a bare leaf such as `[:home home]`, a map, or a vector of pairs with a malformed entry. Wrap it: `["/" [:home home]]`. | [route-tables.md](route-tables.md) |
| `A route leaf must be [handler-keyword component], got: …` | A leaf has no component or more than two elements. | [route-tables.md](route-tables.md) |
| `Unsupported route table shape: … — a leaf must be [handler-keyword component]; a table must be a map or a vector of [pattern matched] pairs` | A path maps to a bare keyword, nil or a function. Write `[:handler page]`. | [route-tables.md](route-tables.md) |
| `No method in multimethod 'bangmod.router.internal/routed-component' for dispatch value: :__default` | `[views/matched-route-panel]` rendered before `router/start!`. Start the router first. | [startup.md](startup.md) |
| `Cannot form URI without a value given for :id parameter` | `url-for` got no value, nil or `false` for a plain `:id`. Or `navigate!` got the keyword of a route with params. Pass the param, or pass `navigate!` a `url-for` result. | [links.md](links.md) |
| `No parameter found in params for key :id` | The same, for a typed segment such as `[long :id]`. | [links.md](links.md) |
| `Parameter value of abc (key :id) is not compatible with the route pattern …` | `url-for` got a value the typed segment rejects: a non-number for `[long :id]`, a string for a UUID segment, a slash for `[#"[^/]+" :id]`. | [links.md](links.md) |
| `No protocol method IHistory.set-token! defined for type null` or `No protocol method IHistory.start! defined for type null` | `navigate!` or `start!` ran under Node. Both need a browser. | [testing.md](testing.md) |
| `Cannot find module 'react'`, or `'xmlhttprequest'`, in a Node test | The `:node-test` build lacks npm `react`, or the pages require `bangmod.http-api.core` and `xmlhttprequest` is not installed. | [testing.md](testing.md) |
| `URIError: URI malformed` from `match-path` or on navigation | The URL has a `%` that is not part of an escape. Build queries with `{:query m}` in `url-for`, and encode path values with `js/encodeURIComponent`. | [links.md](links.md) |
| `Endpoint not found: …` when a page renders | Not a router error. The namespace with the `defapi` was never loaded. Require it from the startup namespace. | [startup.md](startup.md) |

## Symptoms

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| The default page shows for a valid-looking ID | The ID has characters a plain `:id` does not match: a space, `@`, `%` or a non-ASCII letter. Use `[#"[^/]+" :id]`. | [route-tables.md](route-tables.md) |
| The default page shows for `/projects/` or `/Projects` | A match is exact. A trailing slash and letter case both count. | [route-tables.md](route-tables.md) |
| "No component found for this route." | No route matched and `start!` got no `:default-component`. | [startup.md](startup.md) |
| `/projects/new` opens the detail page | A capture comes first, or the branches are in a map. Use an ordered vector with the literal first. | [route-tables.md](route-tables.md) |
| The wrong page of two features opens | Two tables match the URL and the first registered wins. Check with `router/match-path`. | [testing.md](testing.md) |
| The page shows the previous record | The page stays mounted when only the params change, and the child that owns the data has no key. Key it by the ID. | [current-route.md](current-route.md) |
| A page function gets nil for its argument | Pages receive no arguments. Read `@router/atom-params` in the page. | [current-route.md](current-route.md) |
| `(= id (:id project))` is always false, or a lookup by ID finds nothing | A string from the route, a number from the API. Type the pattern with `[long :id]`. | [route-tables.md](route-tables.md) |
| `(= page 2)` is false for `?page=2` | Query values are always strings. Convert once in the page. | [current-route.md](current-route.md) |
| A param shows `%26` or other escapes | A `[#"[^/]+" :id]` value is only partly decoded. Pass it through `js/decodeURIComponent` once. | [route-tables.md](route-tables.md) |
| A param holds `"/"` or another param's value | A capturing group in a regex segment shifted the values. Write `(?:…)`. | [route-tables.md](route-tables.md) |
| A link goes to the current page or nowhere | `url-for` got an unknown handler and returned `""`. Fix the name and cover the link in a test. | [links.md](links.md) |
| A link ends with a bare `?` | `url-for` got `{:query {}}`. Pass nil for no query. | [links.md](links.md) |
| A download link, or a link to a page outside the app, shows the default page | The router took the click. Add `:data-pushy-ignore "true"`. | [links.md](links.md) |
| An in-page `#anchor` link does nothing | The same. The router drops the fragment. Add `:data-pushy-ignore "true"`. | [links.md](links.md) |
| `navigate!` does nothing | The target is the current URL, which is not pushed again. It cannot refresh a page. | [links.md](links.md) |
| `navigate!` shows the default page and the address does not change | The keyword is unknown, so `url-for` gave `""`. Fix the handler name. | [links.md](links.md) |
| `(router/navigate! :projects/detail :id 42)` throws, with a compile warning `Wrong number of args (3) passed to bangmod.router.core/navigate!` | `navigate!` takes one argument and drops the rest. Pass `(router/url-for :projects/detail :id 42)`. | [links.md](links.md) |
| Deep links fail on reload only | The server does not return the app's HTML for the path. | [startup.md](startup.md) |
| A new route shows the default page until the next click | Its table was registered after `router/start!`. Register every table first. | [startup.md](startup.md) |
| An edit to a page function, a table or the `:default-component` does not show after hot reload | The router keeps the functions and tables it was given at startup. Reload the page, and keep page functions thin. | [startup.md](startup.md) |
| A handler named `:default` shows the fallback | `start!` installs the fallback under `:default`. Rename the handler. | [route-tables.md](route-tables.md) |
