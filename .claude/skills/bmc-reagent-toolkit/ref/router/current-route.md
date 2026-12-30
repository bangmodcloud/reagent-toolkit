# Read the current route in a page

Aliases: `router` = `bangmod.router.core`, `r` = `reagent.core`.

How a page gets its path params and query values, and how to keep per-record state from leaking
into the next record. Read it when writing any page that depends on the URL.

```clojure
(defn project-notes
  "Owns state for one project: the draft belongs to the ID it was opened for."
  [id tab page]
  (r/with-let [draft (r/atom "")]
    [:section
     [:h1 "Project " id]
     [:p "Tab " tab ", page " page]
     [:textarea {:value     @draft
                 :on-change #(reset! draft (.. % -target -value))}]]))

(defn project-page []
  (let [{:keys [id]}       @router/atom-params
        {:keys [tab page]} @router/atom-query-params
        page               (if page (js/parseInt page 10) 1)]
    (when id
      ^{:key id} [project-notes id (or tab "overview") page])))

(def routes
  ["" {["/projects/" :id] [:projects/detail project-page]}])
```

At `/projects/42?tab=logs&page=2` the page passes `"42"`, `"logs"` and `2` down. Going on to
`/projects/43` changes the key, so `project-notes` mounts again with an empty draft.

## The reactions

Deref them in a component's render. Reagent re-renders it when the value changes.

| Reaction | At `/projects/42?tab=logs` | With nothing to give |
| --- | --- | --- |
| `@router/atom-matched-route` | `:projects/detail` | `:default` when no route matches |
| `@router/atom-params` | `{:id "42"}`, or `{:id 42}` under `[long :id]` | `{}` |
| `@router/atom-query-params` | `{:tab "logs"}` | `{}` |

A component outside the panel can read them too, for example to mark the current link:

```clojure
(defn nav []
  (let [current @router/atom-matched-route]
    [:nav
     [:a {:href  (router/url-for :projects/detail :id "p-1")
          :class (when (= :projects/detail current) "active")}
      "Project p-1"]]))
```

## Rules

- **Pages receive no arguments.** The panel renders `[page]`, so a page written as
  `(defn project-page [id] …)` gets nil. Deref the reactions in the page and pass plain values
  down.
- **The page stays mounted when only params or the query change**, such as from `/projects/42` to
  `/projects/43`. `r/with-let` bindings run once per mount and do not run again when arguments
  change. Without a key, a child keeps the request, stream, form or other state it made for the
  first ID, and the page shows the previous record.
- **Key the child that owns a request, stream or form by the ID it was opened for**:
  `^{:key id} [project-notes id]`. A new key unmounts the old child and mounts a fresh one.
  The patterns for such children are in [../http-api/http-view.md](../http-api/http-view.md),
  [../http-api/sse-view.md](../http-api/sse-view.md) and
  [../form/basic-form.md](../form/basic-form.md).
- Two handlers that use the same page function keep one mounted instance in the same way. Put
  `@router/atom-matched-route` in the key when state must not carry over between them.
- **Query values are always strings**, and the keys are keywords: `?page=2` gives
  `{:page "2"}`. Convert once in the page, or `(= page 2)` is false and arithmetic goes wrong. A
  missing key is nil, so give a default.
- For a repeated query key the last one wins. `+` is not decoded to a space, `%20` is. A key
  with no `=` gives `""`. A raw `=` inside a value cuts it: `?x=1=2` gives `"1"`. Encode values
  with `js/encodeURIComponent`, or build the link with `router/url-for`, which does.
- A path param has the type of its pattern. A plain `:id` is a string and matches only
  `[A-Za-z0-9-_.]+`. `[long :id]` gives a number. `"42"` and `42` are not equal, so compare and
  key with one type. The patterns are in [route-tables.md](route-tables.md).
- When no route matches, `@router/atom-matched-route` is `:default`, not nil, and both param maps
  are `{}`.
- Never call `router/navigate!` during render. It can unmount the page in the middle of a
  render. Call it from an event handler or a callback.
- `router/start!` also mirrors the route to app-db at `[:_router :matched-route]` and the tables
  at `[:_router :app-routes]`. That copy is the raw match: `:route-params` can be missing,
  `:handler` is missing when nothing matches, and it changes one re-frame event later than the
  reactions. Prefer the reactions.
