# Write a route table

Aliases: `router` = `bangmod.router.core`.

How to map URLs to pages: the shapes a table can take, when order matters, and the type each path
param pattern hands to the page. Read it before adding or changing a route.

```clojure
(defn home-page [] [:h1 "Home"])
(defn profile-page [] [:h1 "Profile"])
(defn billing-page [] [:h1 "Billing"])
(defn projects-page [] [:h1 "Projects"])
(defn new-project-page [] [:h1 "New project"])

(defn project-page []
  (when-let [id (:id @router/atom-params)]      ; a number, because the pattern is [long :id]
    [:h1 "Project " id]))

(defn tag-page []
  (when-let [tag (:tag @router/atom-params)]    ; a string that is only partly decoded
    [:h1 "Tag " (js/decodeURIComponent tag)]))

;; A map. Its branches cannot overlap, so their order does not matter.
(def account-routes
  ["" {"/"         [:home home-page]
       "/settings" {"/profile" [:settings/profile profile-page]
                    "/billing" [:settings/billing billing-page]}}])

;; A vector of pairs, tried from the top. The literal "/new" comes before the captures.
(def project-routes
  ["/projects" [[""                         [:projects/list projects-page]]
                ["/new"                     [:projects/new new-project-page]]
                [["/" [long :id]]           [:projects/detail project-page]]
                [["/tags/" [#"[^/]+" :tag]] [:projects/tag tag-page]]]])

(defn register-routes! []
  (router/register-routes account-routes)
  (router/register-routes project-routes))
```

Call `register-routes!` once at startup, before `router/start!`. The order is in
[startup.md](startup.md).

## Shapes

A table is `[pattern matched]`. Patterns concatenate from the outside in, so `"/projects"` and
`["/" [long :id]]` above make `/projects/42`. `matched` is one of:

| Shape | Use |
| --- | --- |
| `[:projects/detail project-page]` | A leaf: the handler keyword and the page component. |
| `{pattern matched}` | Branches that cannot overlap. A map has no order. |
| `[[pattern matched] [pattern matched]]` | Branches tried in order. Put literals before captures. |

## Path params and their types

The pattern decides what matches, and the type of the value in `@router/atom-params` and in
`router/match-path`.

| Segment | Matches | Value |
| --- | --- | --- |
| `:id` | `[A-Za-z0-9-_.]+` only | String |
| `[long :id]` | `-?\d{1,19}` | **Number** |
| `[#"\d+" :id]` | The regex | String |
| `[#"[^/]+" :id]` | Anything but a slash | String, decoded except for the escapes of `% / ? # & = + : ; , @ $` |
| `[bidi.bidi/uuid :id]` | A UUID | `cljs.core/UUID` |
| `[keyword :tab]` | A letter, then letters, digits and `* + ! - _ ? .` | Keyword |

- **A plain `:id` is a string and matches only `[A-Za-z0-9-_.]+`.** A space, `@`, `%` or a
  non-ASCII letter in the segment matches nothing, and the default component shows. For such
  values use `[#"[^/]+" :id]` and encode the value in `url-for`.
- **`[long :id]` yields a number.** `"42"` and `42` are not equal, so the wrong type breaks every
  comparison and key in the page: `(= id (:id project))` is always false and `(get by-id id)`
  finds nothing. If the API returns numeric IDs, type the pattern, or convert once where the page
  reads the param.
- In the same way `[bidi.bidi/uuid :id]` yields a `cljs.core/UUID` and `[keyword :tab]` a keyword,
  not a string. Compare each with a value of its own type.
- `[long :id]` reads the digits as a JavaScript number. An ID above 9007199254740991 loses
  precision. Keep such IDs as strings with `[#"\d+" :id]`.
- A `[#"[^/]+" :id]` value arrives only partly decoded: `"ชา & cake"` comes back as
  `"ชา %26 cake"`. Pass it through `js/decodeURIComponent` once before showing or comparing it.
- Inside a regex segment write groups as `(?:…)`. A capturing group shifts the values of the
  params after it: with `["/" [#"(a|b)" :kind] "/" :id]` the path `/a/7` gives
  `{:kind "a" :id "/"}`.

## Rules

- A match is exact. `/projects/` does not match `/projects`, and case matters. A URL that fits no
  route shows the default component.
- **Use a vector of pairs when two branches can match one path, with the literal before the
  capture.** The pairs are tried from the top. With a capture first, or in a map, `/projects/new`
  can reach a plain `:id` capture and open the detail page with the ID `"new"`.
- A leaf is exactly `[handler-keyword component]`. A bare keyword, a missing component or a
  malformed pair throws in `register-routes`, with the offending form in the message. The page
  component is rendered with no arguments.
- Handler names are global. Namespace them by feature, such as `:billing/detail` and
  `:projects/detail`. Registering a name twice throws `Duplicate route registration for …` in
  development. In production it logs an error and the later component replaces the earlier one.
- Do not name a handler `:default`. `router/start!` installs the fallback under that name and
  replaces the page.
- Each feature can register its own table. The first **registered** table that matches wins, and
  two names that claim one URL are not reported. Test them with `router/match-path`, see
  [testing.md](testing.md).
- In the browser a literal string is read as a regular expression. `"/v1.0"` also matches
  `/v1x0`, and `+ * ? ( ) [ |` change the match. Keep literals to letters, digits, `/`, `-`
  and `_`.
- Pages name routes by keyword through `router/url-for`, so they never require the namespace that
  holds the tables. That avoids a cycle, because the tables require the pages.
- The server must answer deep links with the app's HTML, or a reload of `/projects/42` fails.
  Under shadow-cljs use `:push-state/index "index.html"` in `:dev-http`.
