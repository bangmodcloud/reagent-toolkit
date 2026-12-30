# Router reference

`bangmod.router.core` as `router` and `bangmod.router.views` as `views`, version 0.10.1. bidi
matches paths and pushy drives browser history. A basic table and `init!` are in
[SKILL.md](../SKILL.md#routes-and-startup).

- [API](#api)
- [Route tables](#route-tables)
- [Path params and their types](#path-params-and-their-types)
- [Read the current route](#read-the-current-route)
- [Build links](#build-links)
- [Navigate](#navigate)
- [Start and reload](#start-and-reload)
- [Test a table](#test-a-table)
- [Common mistakes](#common-mistakes)

## API

| Call | Result |
| --- | --- |
| `(router/register-routes table)` | Adds one `[pattern matched]` table. Throws on a malformed one. |
| `(router/start! {:default-component c})` | Matches the current URL and starts listening. Browser only, once. |
| `[views/matched-route-panel]` | Renders the matching page, or the default component. Mount it after `start!`. |
| `(router/url-for handler :param value … {:query m})` | A path string. |
| `(router/navigate! handler-or-path)` | Pushes a URL. One argument. Browser only. |
| `(router/match-path path)` | `{:handler kw :route-params {…} :query-params {…}}`, or nil. No browser or `start!` needed. |
| `(router/registration-report)` | `:routed`, `:registered`, `:duplicates`, `:orphan-routes` and `:orphan-registrations`. |
| `@router/atom-matched-route` | Current handler keyword, `:default` when nothing matches. |
| `@router/atom-params`, `@router/atom-query-params` | Maps, `{}` when empty. |

There is no guard or redirect hook. Decide in a component, as the
[session example](integration.md#start-the-app) does.

## Route tables

A table is `[pattern matched]`. Patterns concatenate from the outside in. `matched` is one of:

| Shape | Use |
| --- | --- |
| `[:orders/detail order-page]` | Leaf: handler keyword and component. A bare keyword throws. |
| `{pattern matched}` | Branches that cannot overlap. A map has no order. |
| `[[pattern matched] [pattern matched]]` | Branches tried in order. Put literals before captures. |

```clojure
(defn orders-page [] [:h1 "Orders"])
(defn new-order-page [] [:h1 "New order"])
(defn order-page [] [:h1 "Order " (:id @router/atom-params)])
(defn tag-page [] [:h1 "Tag " (:tag @router/atom-params)])

(def order-routes
  ["/orders" [[""                         [:orders/list orders-page]]
              ["/new"                     [:orders/new new-order-page]]
              [["/" [long :id]]           [:orders/detail order-page]]
              [["/tags/" [#"[^/]+" :tag]] [:orders/tag tag-page]]]])
```

- A match is exact. `/orders/` does not match `/orders`, and case matters.
- Each feature can register its own table. The first **registered** table that matches wins, and
  two names claiming one URL are not reported. Test them with `match-path`.
- Namespace handler keywords by feature. Registering a name twice throws in development. In
  production it logs an error and the later component wins.
- The server must answer deep links with the app's HTML. Under shadow-cljs use
  `:push-state/index "index.html"` in `:dev-http`.

## Path params and their types

The pattern decides both what matches and the type in `atom-params` and `match-path`.

| Segment | Matches | Value |
| --- | --- | --- |
| `:id` | `[A-Za-z0-9-_.]+` only | String |
| `[long :id]` | `-?\d{1,19}` | **Number** |
| `[#"\d+" :id]` | The regex | String |
| `[#"[^/]+" :id]` | Anything but a slash | String, decoded except for the escapes of `% / ? # & = + : ; , @ $` |
| `[bidi.bidi/uuid :id]` | A UUID | `cljs.core/UUID` |

- A plain `:id` does **not** match a space, `@`, `%` or non-ASCII letters, and the page falls
  through to the default component. For such values use the `[^/]+` form and encode the param in
  `url-for`.
- A `[^/]+` param arrives only partly decoded: `"ชา & cake"` comes back as `"ชา %26 cake"`. Pass
  it through `js/decodeURIComponent` once before showing or comparing it.
- `"42"` and `42` are not equal. Compare and key with one type. If the API returns numeric IDs,
  use `[long :id]`, or convert once where the page reads the param.

## Read the current route

Pages get **no arguments**. Deref the reactions in the page and pass plain values down.

```clojure
(defn logs-page []
  (let [{:keys [id]}  @router/atom-params
        {:keys [tab]} @router/atom-query-params]
    ^{:key id} [:section
                [:h1 "Project " id]
                [:p "Tab: " (or tab "overview")]]))
```

- When only params or the query change, the page **stays mounted**. Key the child that owns a
  request, stream or form by the ID it was opened for, such as `^{:key id} [project-live id]`.
- Query values are always strings. For a repeated key the last one wins. `+` is not decoded to
  a space.
- `start!` mirrors state to app-db at `[:_router :matched-route]` and `[:_router :app-routes]`.
  There `:route-params` can be missing, and `:handler` is missing when nothing matches. Prefer
  the reactions.

## Build links

With `order-routes` registered:

```clojure
(router/url-for :orders/list)                                        ;; => "/orders"
(router/url-for :orders/detail :id 42)                               ;; => "/orders/42"
(router/url-for :orders/detail :id 42 {:query {:tab "logs"}})        ;; => "/orders/42?tab=logs"
(router/url-for :orders/tag :tag (js/encodeURIComponent "ชา & cake")) ;; path params are not encoded
```

- An **unknown handler returns `""`**, or only the query string, so a typo gives a dead link.
  Cover links in a test. A missing or nil path param throws, and so does one the typed pattern
  rejects.
- Path param strings go in **unencoded**. Query values are encoded.
- Pass query values as strings or numbers. A keyword keeps its colon and nil gives `k=`.
  `{:query {}}` leaves a trailing `?`, so pass nil for no query.

## Navigate

- `(router/navigate! :home)` takes a route without params. For the rest pass a `url-for` result.
  A second argument is an error.
- Call it from event handlers, promise callbacks or lifecycle callbacks, after `start!`. Never
  during render.
- It pushes a history entry and cannot replace one. Navigating to the **current URL does
  nothing**, so it cannot refresh a page.
- Prefer `[:a {:href (router/url-for …)}]` for links. The router handles plain left clicks on
  same-origin links even when no route matches. It leaves modified clicks and
  `target="_blank"` or `"_self"` to the browser.
- Add `:data-pushy-ignore "true"` to links for files and pages outside the app, and to
  **in-page `#anchor` links**. Otherwise the click is taken over and the fragment is lost.

## Start and reload

- Order: `register-routes` for every table, `start!`, then mount the panel. A table registered
  after `start!` applies from the next navigation. Mounting the panel before `start!` throws.
- A table holds the component function it was given. After a hot reload, edits to the **page
  function itself** need a full page reload, while edits to components it renders show at once.
  Keep page functions thin.
- Reload the page after editing a table too. Registering it again counts as a duplicate.

## Test a table

`match-path` uses the same matching as navigation and changes nothing, so it runs under Node.
The registry is global with no reset. Register once, with names unique in the test run, or
test the app's own tables. See [Node setup](integration.md#test-under-node).

```clojure
(defonce registered (router/register-routes order-routes))

(deftest order-urls
  (is (= {:handler :orders/detail :route-params {:id 42} :query-params {:tab "logs"}}
         (router/match-path "/orders/42?tab=logs")))
  (is (= :orders/new (:handler (router/match-path "/orders/new"))))
  (is (nil? (router/match-path "/orders/abc"))))

(deftest order-links
  (doseq [[handler & params] [[:orders/list] [:orders/new] [:orders/detail :id 42]]]
    (is (= handler (:handler (router/match-path (apply router/url-for handler params)))))))
```

`match-path` always returns those three keys, or nil with no match. `registration-report`
compares names only. It finds duplicates and orphans, not overlapping URLs.

## Common mistakes

| Symptom | Cause and fix |
| --- | --- |
| The default page shows for a valid-looking ID | The ID has characters `:id` does not match. Use `[#"[^/]+" :id]`. |
| `/orders/new` opens the detail page | A capture comes first, or the branches are in a map. Use an ordered vector. |
| The page shows the previous record | The child that owns the data has no key. |
| A link goes to the current page or nowhere | `url-for` got an unknown handler and returned `""`. |
| `(= id (:id project))` is always false | String from the route, number from the API. Type the pattern. |
| A download link shows the default page | Add `:data-pushy-ignore "true"`. |
| Deep links fail on reload only | The server does not return the app's HTML. |
