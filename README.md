# PREFACE
#### What is reagent-toolkit (and why I built it)?
A collection of utility libraries designed to make SPA development with **Reagent** and **re-frame** dead simple to write and read. 
In the era of AI-assisted coding, keeping code short, clean, and predictable matters more than ever. That’s the main goal of this toolkit.
#### Quick Look: Server-side, Filterable Data Table
See how `http`, `dtable`, and `form` work together:
```
(http/defapi :user-search {:base-url "/api"}
  {:page {:method :get :uri "/user-search"}})

(defn server-users []
  (r/with-let [pagination  (dtable/create-pagination {:page 1 :page-size 10})
               filter-form (form/create-form :user-search-filter)
               form-data   (r/reaction {:email-start-with
                                        (form-api/get-field-display-value filter-form :email)})
               users       (dtable/serverside-data
                             (http/execute :user-search :page
                                           {:params (merge @form-data @pagination)}))
               table       (dtable/create {:data        users
                                           :row-fetcher #(:data %)
                                           :pagination  pagination})]
    (let [{:keys [data error loading?] :as response} @users]
      [:<>
       [:label "Email starts with "
        [:input (form-api/register-field filter-form :email {:default-value ""})]]
       [:table.table {:aria-busy loading?}
          [:thead [:tr [:th "Name"] [:th "Email"]]]
          [:tbody
           (dtable/table-rows table [{:keys [name email]}]
             [:tr [:td name] [:td email]])]]
       [dtable/pagination table]])))
```
###### Note: English isn't my first language, so the docs below were written with the help of AI.

## reagent-toolkit

Build forms, fetch data over HTTP or GraphQL, route between pages and page through tables in
[Reagent](https://reagent-project.github.io/).
Each feature ships as a separate ClojureScript library, so you can start with just one.

| I want to… | Library | Start here |
| --- | --- | --- |
| Validate inputs, submit a form or edit a list of rows | [reagent-form](docs/form.md) | [Build a form](docs/form.md#quick-start) · [Add and remove rows](docs/form.md#add-and-remove-rows) |
| Fetch JSON, send a command or display live updates | [reagent-http-api](docs/http-api.md) | [Make a request](docs/http-api.md#quick-start) · [Follow a stream](docs/http-api.md#show-live-updates) |
| Query a GraphQL API, change data or follow it live | [reagent-graphql-api](docs/graphql-api.md), [not released yet](#use-reagent-graphql-api-before-its-release) | [Run a query](docs/graphql-api.md#quick-start) · [Follow live data](docs/graphql-api.md#show-live-data) |
| Show a page for a URL and support browser history | [reagent-router](docs/router.md) | [Start the router](docs/router.md#quick-start) · [Test a URL](docs/router.md#test-a-route-table) |
| Show a long list one page at a time | [reagent-datatable](docs/datatable.md) | [Build a table](docs/datatable.md#quick-start) · [Filter it](docs/datatable.md#filter-with-a-form) · [Load pages from the server](docs/datatable.md#load-pages-from-the-server) |

## Installation

In a ClojureScript app with React and React DOM available, add the entries you need
to the `:deps` map in `deps.edn`. These four libraries are available on Clojars. The fifth,
[`reagent-graphql-api`](#use-reagent-graphql-api-before-its-release), comes with the next
release.

```clojure
{:deps {io.github.bangmodcloud/reagent-form      {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-http-api  {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-router    {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-datatable {:mvn/version "0.11.0"}}}
```

**Upgrading from 0.8.0?** HTTP request reactions now start empty and each SSE
stream has its own state. See the [migration notes](CHANGELOG.md#090---2026-12-17).

**Using `reagent-datatable` 0.10.0?** Its pages now count from 1 instead of 0, so code that
names a page has to change. See the [migration notes](CHANGELOG.md#0101---2026-12-30).

### Use reagent-graphql-api before its release

`reagent-graphql-api` is not on Clojars yet. It comes with the next release after 0.11.0.
Until then, point your app at a checkout of this repository. This example expects the
checkout next to your app, so change the path if yours is elsewhere.

```clojure
{:deps {io.github.bangmodcloud/reagent-graphql-api
        {:local/root "../reagent-toolkit/modules/reagent-graphql-api"}}}
```

It works beside the other libraries from Clojars, as none depends on another.

### Install from Git

To use a specific revision, replace the Clojars entry for that module with a Git
dependency. This example pins the router to v0.9.0.

```clojure
{:deps {io.github.bangmodcloud/reagent-router
        {:git/url   "https://github.com/bangmodcloud/reagent-toolkit.git"
         :git/tag   "v0.9.0"
         :git/sha   "022725ba8c61d7c516c3f1ba1addc635e0c67dfe"
         :deps/root "modules/reagent-router"}}}
```

All modules share the same `:git/url`. For another library, change both the dependency
name and `:deps/root` to match its directory under [modules](modules). `reagent-datatable`
is there from v0.10.0 on, and `reagent-graphql-api` from the release after v0.11.0 on.

### Add the Claude Code skill

The [toolkit skill](.claude/skills/bmc-reagent-toolkit) teaches Claude Code these
libraries. Copy the whole directory, because `SKILL.md` is only an index: it links to one
short guide for each task, in the `ref/` folder. It needs nothing else from this repository.

From the root of your app, copy it from your checkout of this repository. This example
expects the checkout next to your app, so change the path if yours is elsewhere.

```sh
mkdir -p .claude/skills
rm -rf .claude/skills/bmc-reagent-toolkit
cp -R ../reagent-toolkit/.claude/skills/bmc-reagent-toolkit .claude/skills/
```

Commit the copied files with your app. When you upgrade the libraries, update the checkout
and run the same commands again. The `rm` removes the old copy first, so that guides which
were renamed or removed do not stay behind.

## Try a form

With just `reagent-form` installed, render `[greeting]` in an existing Reagent view.
Submit an empty name to see the validation message, then enter a name and try again.

```clojure
(ns example.greeting
  (:require [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [clojure.string :as str]
            [reagent.core :as r]))

(defn required [value]
  (when (str/blank? value) "Enter your name."))

(defn greeting []
  (r/with-let [f (form/create-form :greeting)
               saved (r/atom nil)
               submit (form/create-form-submission f [_ {:keys [name]} dispatch]
                        (reset! saved name)
                        (dispatch nil))]
    [:form {:on-submit submit}
     [:label "Name " [:input (form-api/register-field f :name {:validators [required]})]]
     (when-let [error (form-api/get-field-display-error f :name)]
       [:p {:role "alert"} error])
     [:button {:type "submit"} "Say hello"]
     (when @saved [:p "Hello, " @saved "!"])]))
```

`register-field` supplies the input props. The submit handler runs only after validation
passes. Here `(dispatch nil)` reports success. For a server request, you can
[dispatch a promise](docs/form.md#send-the-form-to-a-server) instead.

## Real-world example

[Shop Web](example/shop-web) is a small online shop that uses the form, HTTP and router
libraries together for sign-in, a live product catalog, orders, payments and shipment tracking.

| Library | Examples in Shop Web |
| --- | --- |
| reagent-form | [Sign-in and registration forms](example/shop-web/src/shop/web/feature/authentication/view_login.cljs) · [Reusable form fields and submission buttons](example/shop-web/src/shop/web/component/form.cljs) |
| reagent-http-api | [Endpoint definitions](example/shop-web/src/shop/web/api/orders.cljs) · [Form submissions over HTTP](example/shop-web/src/shop/web/common/command.cljs) · [Live order updates with SSE](example/shop-web/src/shop/web/feature/orders/view_detail.cljs) |
| reagent-router | [Router initialization](example/shop-web/src/shop/web/core.cljs) · [Routes with path parameters](example/shop-web/src/shop/web/feature/orders/routes.cljs) · [Rendering the matched route](example/shop-web/src/shop/web/view.cljs) |

See the [example README](example/shop-web/README.md) for setup and configuration.
The browser app requires a compatible Shop API backend, which is external to this repository.

## Design

The modules share a version and release together. Each ships its own sources and
dependency list, and none depends on another. The form and datatable libraries work with
Reagent alone. The HTTP and GraphQL clients can mirror results into
[re-frame](https://day8.github.io/re-frame/), and the router publishes route state there when
it starts. The GraphQL client also keeps its connections in the re-frame app-db.

The root [deps.edn](deps.edn) loads each module via `:local/root`, so edits under
`modules/` are available to the REPL and tests without an install step.

## Development

Use the Clojure CLI, a JDK and Node.js. [CI](.github/workflows/ci.yml) uses Java 21
and Node 20. From the repository root, start a REPL with `clojure -M:dev` or run
the same checks as CI.

```sh
clojure -M:test -m shadow.cljs.devtools.cli compile test
node target/node-tests.js
clojure -M:test -m shadow.cljs.devtools.cli compile lib-check
clojure -T:build jar-all
```

The Node tests exercise the logic that runs without a browser. `lib-check` also
compiles the browser-facing namespaces and an example of each macro. It resolves React
to globals, so these checks need no npm install. The jars land in `target/`.

### Build and release

- Run `clojure -T:build install-all` to try the modules from your local Maven repository.
- To build one jar, run `clojure -T:build jar :module '"reagent-router"'` in Bash.
- `clojure -T:build clean` removes `target/`. See [build.clj](build.clj) for all tasks.
- To release, update the [changelog](CHANGELOG.md) and dependency examples, then tag
  the release commit `vX.Y.Z` and push the tag. The [release workflow](.github/workflows/release.yml)
  runs the checks and publishes every module with `deploy-all`. It sets
  `RELEASE_VERSION` from the tag and reads `CLOJARS_USERNAME` and `CLOJARS_PASSWORD`
  (a [deploy token](https://github.com/clojars/clojars-web/wiki/Deploy-Tokens)) from GitHub secrets.

## License

[MIT](LICENSE) © 2026 bangmodcloud
