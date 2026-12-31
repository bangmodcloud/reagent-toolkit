# Start an app without a login

Aliases: `router` = `bangmod.router.core`, `views` = `bangmod.router.views`,
`dom` = `reagent.dom.client`.

The startup order for an app whose pages are all public: register every table, start the router,
then mount the panel. It also covers hot reload. An app with a login needs the session check and
the `app` component in [../app/startup.md](../app/startup.md) instead of this `init!`.

```clojure
(defn home [] [:a {:href (router/url-for :projects/detail :id 42)} "Project 42"])
(defn not-found [] [:h1 "Page not found"])

(defn project-page []
  (when-let [id (:id @router/atom-params)]      ; the string "42", the pattern is a plain :id
    [:h1 "Project " id]))

(def routes
  ["" {"/"                [:home home]
       ["/projects/" :id] [:projects/detail project-page]}])

(defonce root (delay (dom/create-root (js/document.getElementById "app"))))

(defn ^:dev/after-load render! []
  (dom/render @root [:main [views/matched-route-panel]]))

(defn init! []
  (router/register-routes routes)
  (router/start! {:default-component not-found})
  (render!))
```

The HTML needs `<div id="app"></div>`. Call `init!` once, as the build's `:init-fn`:

```edn
{:dev-http {8080 {:root "public" :push-state/index "index.html"}}
 :builds   {:app {:target  :browser
                  :modules {:main {:init-fn app.core/init!}}}}}
```

## `start!` options

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:default-component` | No | A `div` with the text "No component found for this route." | A component of no arguments. The panel renders it when no route matches. |

## The order

1. **Declare endpoints and set auth hooks.** If pages call `bangmod.http-api.core`, require the
   namespaces that hold `defapi` from the startup namespace. A call to an undeclared endpoint
   throws `Endpoint not found: …`. Auth hooks, if the app has any, are set first in `init!`, see
   [../http-api/auth.md](../http-api/auth.md). An app with GraphQL calls `graphql-api/make-api` here
   too, see [../graphql-api/spec.md](../graphql-api/spec.md).
2. **Register every table** with `router/register-routes`. With one table per feature, call it
   once for each. A table registered after `start!` is ignored until the next navigation, so its
   URL shows the default component on first load.
3. **Call `router/start!`.** It installs the fallback, matches the current URL and starts to
   listen for Back, Forward, `navigate!` and link clicks. It needs a browser.
4. **Mount `[views/matched-route-panel]`.** If it renders before `start!` has run, it throws
   `No method in multimethod 'bangmod.router.internal/routed-component'` for the dispatch value
   `:__default`, and the page stays blank.

## Rules

- The panel renders the matched page with **no arguments**. A page reads its params from
  `@router/atom-params`. A plain `:id` gives a string, `[long :id]` a number.
- The page **stays mounted** when only its params change. Key the child that owns a request,
  stream or form by the ID it was opened for, such as `^{:key id} [project-view id]`, or it keeps
  showing the previous record. See [current-route.md](current-route.md).
- Pass `:default-component` to `router/start!`, as `init!` does. Without it a URL that matches no
  route shows a `div` with the text "No component found for this route."
- Put what stays on every page, such as a nav, around the panel inside `render!`. Only the panel's
  content changes with the URL.
- Keep `root` in a `defonce` with a `delay`. Hot reload then reuses one React root, and the DOM
  lookup waits until `render!` runs.
- There is no guard or redirect hook. Decide in a component which page to show.
- The server must answer deep links with the app's HTML. Under shadow-cljs use
  `:push-state/index "index.html"` in `:dev-http`.

## Hot reload

`^:dev/after-load` runs `render!` again after each reload. `init!` does not run again, and the
registered tables survive the reload.

- A table holds the component function it was given. An edit to a **page function itself**, or to
  the `:default-component`, shows only after a full page reload. An edit to a component that a
  page renders shows at once. Keep page functions thin.
- Reload the page after editing a table too. Registering it again counts as a duplicate and
  throws `Duplicate route registration for …`.
- For the same reason keep `register-routes` inside `init!`, not at the top level of a
  namespace, and never call `init!` from `render!`. Top-level forms and `render!` run again on
  hot reload.

## Check

- Open a deep link such as `/projects/42` directly and reload it. The page must come back, not
  a server 404.
- Open a URL that has no route. The `:default-component` must show.
