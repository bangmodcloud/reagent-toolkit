# Test routes under Node

Aliases: `router` = `bangmod.router.core`.

How to test which URL opens which page, and that every link resolves, without a browser. Read it
when adding routes, when two tables may overlap, or when a link goes nowhere.

The code block below sits in a test namespace with this `ns` form. It adds the test macros to the
alias above.

```text
(ns app.routes-test
  (:require [bangmod.router.core :as router]
            [cljs.test :refer [deftest is]]))
```

```clojure
(defn projects-page [] [:h1 "Projects"])
(defn new-project-page [] [:h1 "New project"])
(defn project-page [] [:h1 "Project " (:id @router/atom-params)])

(def project-routes
  ["/projects" [[""               [:projects/list projects-page]]
                ["/new"           [:projects/new new-project-page]]
                [["/" [long :id]] [:projects/detail project-page]]]])

(defonce registered (router/register-routes project-routes))

(deftest project-urls
  (is (= {:handler :projects/detail :route-params {:id 42} :query-params {:tab "logs"}}
         (router/match-path "/projects/42?tab=logs")))
  (is (= {:handler :projects/list :route-params {} :query-params {}}
         (router/match-path "/projects")))
  (is (= :projects/new (:handler (router/match-path "/projects/new"))))
  (is (nil? (router/match-path "/projects/abc")))
  (is (nil? (router/match-path "/nowhere?tab=logs"))))

(deftest project-links
  (doseq [[handler & params] [[:projects/list] [:projects/new] [:projects/detail :id 42]]]
    (is (= handler (:handler (router/match-path (apply router/url-for handler params)))))))

(deftest project-registrations
  (let [{:keys [duplicates orphan-routes orphan-registrations]} (router/registration-report)]
    (is (= [] duplicates))
    (is (= [] orphan-routes))
    (is (= [] orphan-registrations))))
```

In an app, require the namespace that holds the tables and register those, so the test covers the
real routes. Do not copy a table into the test.

A `:node-test` build needs npm `react` to load `bangmod.router.core`, and
`npm install --save-dev xmlhttprequest` when the pages require `bangmod.http-api.core`. The build
setup is in [../app/testing.md](../app/testing.md).

## `match-path`

`(router/match-path path)` takes a path with an optional query string, as the browser's location
holds it. It runs the same match as navigation, reads only the registered tables, needs no
`router/start!` and changes no state.

- **Register the tables first.** With none registered every path gives nil.
- A match always has exactly the three keys `:handler`, `:route-params` and `:query-params`. Both
  maps are `{}` when empty.
- No match gives nil, also when the path has a query string. The default component only affects
  rendering.
- `:route-params` values have the type of their pattern: `42` under `[long :id]`, `"42"` under a
  plain `:id`. Query values are always strings. A test that expects the wrong type fails on `=`.
- When two registered tables match one path, the table registered first wins, as it does on
  screen.

## `registration-report`

`(router/registration-report)` compares the handler names in the tables with the names that have
a component.

| Key | What it lists |
| --- | --- |
| `:routed` | Distinct handler names in the stored tables. |
| `:registered` | Names given a component, in registration order, repeats included. |
| `:duplicates` | Names registered more than once. Only a release build records them. A development build throws at the second registration instead. |
| `:orphan-routes` | Names in a stored table that have no component. The panel shows the default component for them. |
| `:orphan-registrations` | Names with a component whose table was not stored. A `register-routes` call that threw halfway leaves them. |

It compares names only. It does not find two names that claim one URL, and it does not render a
page. Catch overlapping URLs with `match-path` tests.

## Rules

- **The registry is global and has no reset.** Register each table once per test run, in a
  `defonce`, in one namespace. A second registration of the same names throws
  `Duplicate route registration for …`.
- Use handler names that are unique in the test run, or test the app's own tables. A table made
  up for one test stays registered for every later test and can match their paths first.
- `router/url-for` runs under Node too. Round-trip every link the app depends on, as
  `project-links` does. An unknown handler makes `url-for` return `""`, which `match-path` turns
  into nil, so the test fails instead of the link.
- `router/start!` and `router/navigate!` need a browser and throw under Node. Keep them out of
  code that a test loads at the top level.
- `match-path` exists from version 0.8.0. For an app on an older version see
  [../app/upgrading.md](../app/upgrading.md).

## Check

- Round-trip `url-for` through `match-path` for each route.
- Assert the literal routes that sit next to a capture, such as `/projects/new`.
