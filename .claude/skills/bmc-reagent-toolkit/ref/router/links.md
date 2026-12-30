# Link to a page and navigate

Aliases: `router` = `bangmod.router.core`.

How to build a URL from a route name with `url-for`, change the page from code with `navigate!`,
and keep the router away from links it must not handle. Read it when adding a link, a redirect
after an action, a download link or an in-page anchor.

```clojure
(defn home-page [] [:h1 "Home"])
(defn project-page [] [:h1 "Project " (:id @router/atom-params)])

(def routes
  ["" {"/"                       [:home home-page]
       ["/projects/" [long :id]] [:projects/detail project-page]}])

(defn nav []
  [:nav
   [:a {:href (router/url-for :home)} "Home"]
   [:a {:href (router/url-for :projects/detail :id 42 {:query {:tab "logs"}})} "Project logs"]
   ;; A file from the server and an in-page anchor. The browser must handle both clicks.
   [:a {:href "/reports/latest.csv" :data-pushy-ignore "true"} "Download CSV"]
   [:a {:href "#top" :data-pushy-ignore "true"} "Back to top"]])

(defn project-actions [id]
  [:div
   [:button {:type "button" :on-click #(router/navigate! :home)} "Home"]
   [:button {:type     "button"
             :on-click #(router/navigate! (router/url-for :projects/detail :id id))}
    "Open project"]])
```

With `routes` registered:

```text
(router/url-for :home)                                            ;; => "/"
(router/url-for :projects/detail :id 42)                          ;; => "/projects/42"
(router/url-for :projects/detail :id 42 {:query {:tab "logs"}})   ;; => "/projects/42?tab=logs"
(router/url-for :home {:query {:b 1 :a "x y"}})                   ;; => "/?a=x%20y&b=1"
(router/url-for :projects/typo)                                   ;; => ""
(router/url-for :projects/typo {:query {:tab "logs"}})            ;; => "?tab=logs"
(router/url-for :projects/detail)                                 ;; throws, :id is missing
(router/url-for :projects/detail :id "abc")                       ;; throws, not a number
```

## `url-for`

`(router/url-for handler :param value … {:query m})` returns a path string.

- **An unknown handler returns `""`**, or only the query string. Nothing throws, so a typo gives
  a link that goes nowhere. Cover the links in a test, see [testing.md](testing.md).
- A missing, nil or `false` path param throws. For a plain `:id` the message is
  `Cannot form URI without a value given for :id parameter`, and for a typed segment
  `No parameter found in params for key :id`.
- A value that the typed pattern rejects throws
  `Parameter value of abc (key :id) is not compatible with the route pattern …`.
  `[long :id]` takes a number or a numeric string. A `[bidi.bidi/uuid :id]` segment takes a UUID
  object, not its string.
- Path param strings go in **unencoded**, and a plain `:id` is not checked. With the pattern
  `["/projects/" :id]`, `:id "a b"` gives `/projects/a b`, which that route does not match. For
  a `[#"[^/]+" :tag]` segment pass `(js/encodeURIComponent value)`.
- Query values are encoded and the keys are sorted. Pass strings or numbers. A keyword keeps its
  colon, and nil gives `k=`.
- `{:query {}}` leaves a trailing `?`. Pass `{:query nil}` or no map for no query.
- Build the query with `:query`, not with `str`. A `%` that is not part of an escape makes the
  router throw `URIError` when the link is clicked.
- `url-for` reads the registered tables. It needs no `router/start!`, and the page does not need
  to require the namespace that holds the tables.

## `navigate!`

- `(router/navigate! :home)` takes a route **without params**. For a route with params pass a
  `url-for` result.
- It takes one argument. Params after the keyword are dropped with only a compile warning, so
  `(router/navigate! :projects/detail :id 42)` throws for the missing `:id`.
- An unknown keyword does not throw. The default component shows and the address stays as it
  was.
- Call it from event handlers, promise callbacks or lifecycle callbacks, after `router/start!`.
  Never during render: it can unmount the page in the middle of a render.
- It pushes a history entry and cannot replace one. Navigating to the **current URL does
  nothing**, so it cannot refresh a page.
- It needs a browser. Under Node it throws
  `No protocol method IHistory.set-token! defined for type null`.

## Clicks on links

- Prefer `[:a {:href (router/url-for …)}]` for links. People can copy them or open them in a new
  tab.
- After `router/start!` the router handles every plain left click on a same-origin link, **even
  when no route matches**. An unmatched path then shows the default component instead of loading
  from the server.
- It leaves these to the browser: clicks with Alt, Ctrl, Meta or Shift, other mouse buttons,
  links with `target="_blank"` or `"_self"`, and links to another origin.
- Add `:data-pushy-ignore "true"` to the `:a` of every file download, every page served outside
  the app, and every **in-page `#anchor` link**. Otherwise the click is taken over and the
  fragment is lost. Any value except `"false"` opts the link out.

## Check

- Round-trip each link: `(router/match-path (router/url-for handler …))` must give the same
  handler back.
