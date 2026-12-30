# reagent-router

Map URLs to Reagent pages, generate links from route names and let the browser's
Back and Forward buttons work. [bidi](https://github.com/juxt/bidi) matches paths.
[pushy](https://github.com/kibu-oss/pushy) handles browser history.

[Install `io.github.bangmodcloud/reagent-router`](../README.md#installation) ·
[Route tables](#route-tables) · [Navigation](#navigating) ·
[Testing](#test-a-route-table) · [Troubleshooting](#troubleshooting)

## Quick start

This app has a home page and a project page. Put `<div id="app"></div>` in your
HTML and call `example.routes/init!` once when the element exists. The example
uses Reagent's `reagent.dom.client` with React 18 or 19.

```clojure
(ns example.routes
  (:require [bangmod.router.core :as router]
            [bangmod.router.views :as views]
            [reagent.dom.client :as dom]))

(defn home []
  [:h1 "Home"])

(defn project []
  (let [{:keys [id]} @router/atom-params
        {:keys [tab]} @router/atom-query-params]
    [:main
     [:h1 "Project " id]
     [:p "Tab: " (or tab "overview")]]))

(defn not-found []
  [:h1 "Page not found"])

(def routes
  ["" {"/"                [:home home]
       ["/projects/" :id] [:project project]}])

(defn app []
  [:div
   [:nav
    [:a {:href (router/url-for :home)} "Home"] " "
    [:a {:href (router/url-for :project :id 42 {:query {:tab "logs"}})}
     "Project logs"]]
   [views/matched-route-panel]])

(defn init! []
  (router/register-routes routes)
  (router/start! {:default-component not-found})
  (dom/render (dom/create-root (.getElementById js/document "app")) [app]))
```

Open `/`, click **Project logs**, then press Back. The URL should change to
`/projects/42?tab=logs` and back to `/`. The navigation stays mounted while
`matched-route-panel` renders the matching page with **no arguments**.

Register all route tables before calling `start!`. It matches the current URL,
installs the fallback and starts listening for changes. Mount the panel after
that. A table added later takes effect on the next navigation.

## Route tables

A table is a `[pattern matched]` pair. Read it from the outer prefix toward
the page. The `matched` half can be any of the following.

| Shape | Meaning |
| --- | --- |
| `[:project project]` | A leaf pairs a handler keyword with the component to render. |
| `{"/profile" [:profile profile]}` | A map adds a path segment and can contain more tables. |
| `[["/new" [:new new-page]] [["/" :id] [:detail detail]]]` | A vector of pairs tries patterns in order. Put specific paths first. |

A bare handler keyword, a leaf missing its component or a malformed pair throws
during registration. Use a vector of pairs whenever order matters. For example,
this alternative to the quick-start project route reserves `/projects/new` so
that `"new"` won't be treated as a project ID.

```clojure
(defn new-project [] [:h1 "New project"])

(def project-routes
  ["/projects" [["/new" [:project-new new-project]]
                [["/" :id] [:project project]]]])
```

### One table per feature

Each feature can expose a table or call `router/register-routes` in its own
initializer. For example, replace the single registration in `init!` with
these two calls, keeping `start!` and the render call at the end.

```clojure
(router/register-routes ["" {"/" [:home home]}])
(router/register-routes project-routes)
```

Across tables, the **first registered table that matches** wins. Use distinct
handler names across features, such as `:billing/detail` and `:projects/detail`.
The router detects repeated names, but two different names can claim the same URL.

### Reading the current route

Deref the reactions from `bangmod.router.core` inside a view. Reagent will update
it when the values change, including when navigation reuses the same component.

| Reaction | At `/projects/42?tab=logs` | When absent |
| --- | --- | --- |
| `@router/atom-matched-route` | `:project` | `:default` for an unmatched URL after startup |
| `@router/atom-params` | `{:id "42"}` | `{}` |
| `@router/atom-query-params` | `{:tab "logs"}` | `{}` |

A plain `:id` captures a string. A typed bidi pattern such as
`["/orders/" [long :id]]` captures `42` as a number in `/orders/42` and rejects
`/orders/abc`. Query keys become keywords and query values remain strings.

A page that opens an [HTTP request or stream](http-api.md#switch-projects-or-users)
in `r/with-let` needs a fresh mount when its ID changes. Read the ID in the page
and key the child that owns the request, for example `^{:key id} [project-live id]`.

### Read the route from re-frame

`start!` also mirrors state into app-db. Use `[:_router :app-routes]` for the
compiled tables and `[:_router :matched-route]` for the current match. Later
updates arrive through re-frame events. The stored match can omit `:route-params`
and has no `:handler` for an unmatched path. It still carries `:query-params`.

## Navigating

Use `url-for` to build a path from a registered handler and pairs of path parameter
names and values. A trailing `{:query m}` adds a query string.

```clojure
(router/url-for :home)                                     ;; => "/"
(router/url-for :project :id 42)                           ;; => "/projects/42"
(router/url-for :project :id 42 {:query {:tab "logs"}})    ;; => "/projects/42?tab=logs"
```

A missing path parameter throws. An unknown handler returns `""`, so a misspelled
name produces a link that goes nowhere. [Test the links](#test-a-route-table) your app
depends on.

Prefer an anchor with `:href` for a link people can copy or open in a new tab.
For a redirect after an action, call `navigate!` from an event handler or a
lifecycle callback. Navigating during render can unmount the page mid-render.

```clojure
(defn project-actions [id]
  [:div
   [:button {:type "button" :on-click #(router/navigate! :home)} "Home"]
   [:button {:type "button"
             :on-click #(router/navigate! (router/url-for :project :id id))}
    "Open project"]])
```

`navigate!` takes one argument, either a keyword for a route without parameters
or a path string. It pushes the URL onto browser history.

### Let the browser handle a link

Pushy handles ordinary same-origin clicks even when no route matches. For a file
or page served outside the app, opt out explicitly.

```clojure
[:a {:href "/reports/latest.csv" :data-pushy-ignore "true"} "Download CSV"]
```

Pushy also leaves external links, modified clicks, non-left clicks and links with
`target="_blank"` or `target="_self"` to the browser.

## Test a route table

`router/match-path` uses the same matching logic as navigation. It reads registered
tables without changing the URL or route state. You can run it in a Node test
build that can load Reagent. Only `start!` and `navigate!` need a browser.
If your pages require `reagent-http-api`, run `npm install --save-dev xmlhttprequest` so
that they load under Node.

The registry persists for the life of the process and has no public reset.
This example assumes an isolated test run. In a shared suite, use a unique
prefix and handler names or test the app's already registered tables.

```clojure
(ns example.routes-test
  (:require [bangmod.router.core :as router]
            [cljs.test :refer [deftest is]]))

(defn page [] [:div])

(defonce registered
  (router/register-routes
    ["/projects" {""                  [:projects page]
                  ["/" :id "/cycles"] [:project-cycles page]}]))

(deftest project-links
  (is (= {:handler :project-cycles
          :route-params {:id "pr-1"}
          :query-params {:tab "open"}}
         (router/match-path "/projects/pr-1/cycles?tab=open")))
  (is (= {:handler :projects :route-params {} :query-params {}}
         (router/match-path "/projects")))
  (is (nil? (router/match-path "/nowhere"))))
```

A successful match always has exactly those three keys. An unmatched path returns
`nil`, even if it has a query string. The default component only affects rendering.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| A deep link works on click but fails on reload | Configure the server to serve the app HTML for client-side routes. The router only runs once that page loads. |
| The panel shows the wrong page | Try `match-path` on the URL. Check table registration order and overlapping patterns. |
| A route name is duplicated | In development (`goog.DEBUG`), registration throws. In production the router logs an error and the later component replaces the earlier one. Use a full page reload after editing registrations during hot reload. |
| The fallback appears | Check the path, parameter constraints and registration order. Without `:default-component`, the panel displays “No component found for this route.” |

### Audit registrations

Run `(router/registration-report)` after initializing features. The report compares
handler names in compiled tables with component registrations.

| Key | What it lists |
| --- | --- |
| `:routed` | Distinct handlers in the tables. |
| `:registered` | Handler registrations in order. |
| `:duplicates` | Names registered more than once. Always empty in development, where the second registration throws instead. In production the name is listed, and `:registered` has it twice. |
| `:orphan-routes` | Handlers without a registration. The panel falls back to the default component. |
| `:orphan-registrations` | Registrations missing from the compiled tables. |

The report checks names. Use `match-path` tests to catch overlapping URLs and render
tests to verify that each registered component works.
