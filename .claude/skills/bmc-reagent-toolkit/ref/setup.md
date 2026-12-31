# Set up the libraries in an app

Aliases: `router` = `bangmod.router.core`.

What a project needs before code from this skill compiles: the dependencies, the npm packages, the
aliases, the namespaces that the startup namespace must require, and a clj-kondo config. Read it
when you add one of the libraries, and before the first change in an app that already has them.

## Dependencies

```edn
{:deps {io.github.bangmodcloud/reagent-form      {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-http-api  {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-router    {:mvn/version "0.11.0"}
        io.github.bangmodcloud/reagent-datatable {:mvn/version "0.11.0"}}}
```

These four libraries are on Clojars. A fifth one, `reagent-graphql-api`, is newer. All share one
version number, and none depends on another. Add only the ones the task needs.

**`reagent-graphql-api` needs a version later than 0.11.0.** At 0.11.0 it does not exist, so
`{:mvn/version "0.11.0"}` does not resolve. Use the version of the release that has it, for the
other libraries too. Before that release, point at a checkout of the toolkit:

```edn
{:deps {io.github.bangmodcloud/reagent-graphql-api
        {:local/root "../reagent-toolkit/modules/reagent-graphql-api"}}}
```

| Library | Arrives with it |
| --- | --- |
| `reagent-form` | Reagent 2.0.1, core.async 1.9.865 |
| `reagent-http-api` | Reagent 2.0.1, re-frame 1.4.7, cljs-ajax 0.8.4, core.async 1.9.865 |
| `reagent-graphql-api` | Reagent 2.0.1, re-frame 1.4.7, core.async 1.9.865, re-graph 0.2.0, cljs-http 0.1.49 |
| `reagent-router` | Reagent 2.0.1, re-frame 1.4.7, bidi 2.1.6, pushy 0.3.8, `com.cemerick/url` 0.1.1 |
| `reagent-datatable` | Reagent 2.0.1 |

The app supplies the rest:

- npm `react` and `react-dom`, 18 or 19.
- `shadow-cljs`, which brings the ClojureScript compiler. No library declares one.
- npm `xmlhttprequest`, only for tests under Node. See [testing.md](app/testing.md).

## Aliases

Every example in this skill uses these aliases. In an existing app keep the aliases it already
uses.

| Alias | Namespace |
| --- | --- |
| `http` | `bangmod.http-api.core` |
| `graphql-api` | `bangmod.graphql-api.core` |
| `form` | `bangmod.form.core` |
| `form-api` | `bangmod.form.api` |
| `router` | `bangmod.router.core` |
| `views` | `bangmod.router.views` |
| `dtable` | `bangmod.datatable.core` |
| `r` | `reagent.core` |
| `dom` | `reagent.dom.client` |
| `a` | `clojure.core.async` |
| `str` | `clojure.string` |

- The macros `form/create-form-submission`, `dtable/table-rows` and `dtable/serverside-data` come
  with the plain `:require` of their namespace. Add no `:require-macros` and no `:refer-macros`.
- Mount with `reagent.dom.client`, as `(dom/render (dom/create-root element) [app])`. The older
  `reagent.dom/render` does not work under React 19.

## What the startup namespace requires

```text
(ns app.core
  (:require [app.api.projects]              ; endpoints, required only so that defapi runs
            [app.routes :as routes]         ; route tables, which require the pages
            [bangmod.http-api.core :as http]
            [bangmod.router.core :as router]
            [bangmod.router.views :as views]
            [reagent.dom.client :as dom]))
```

- **`http/defapi` registers its endpoints when its namespace loads.** A view names an endpoint by
  keyword, so nothing else pulls that namespace into the build. Require every endpoint namespace
  from the startup namespace. Otherwise the first call throws
  `Endpoint not found: detail in API: projects`.
- **A GraphQL API is different.** `graphql-api/make-api` opens a websocket, so call it in the startup
  function and not at the top level of a namespace. See [spec.md](graphql-api/spec.md).
- A route table holds its page components, so the namespace of a table requires the pages. A
  page must never require that namespace back. The build would fail with
  `Circular dependency detected`. A page names a route by keyword through `router/url-for` and
  needs nothing from the tables:

```clojure
(defn home []
  [:a {:href (router/url-for :projects/detail :id 42)} "Project 42"])
```

The startup function itself is in [startup.md](router/startup.md) of the router, and in
[startup.md](app/startup.md) for an app with a login.

## clj-kondo

Put this in `.clj-kondo/config.edn`:

```edn
{:lint-as {reagent.core/with-let clojure.core/let}
 :linters {:unresolved-symbol {:exclude [(bangmod.form.core/create-form-submission)
                                         (bangmod.datatable.core/table-rows)]}}}
```

- `create-form-submission` binds the names in its `[form values dispatch]` vector, and `table-rows`
  binds those in `[row]` or `[row index]`. clj-kondo cannot see that, and without the two excludes
  it reports `Unresolved symbol` for each of those names.
- `dtable/serverside-data` takes an ordinary function call and binds nothing. It needs no entry.
- The `:lint-as` entry is Reagent's own. Without it every `r/with-let` binding is unresolved. Leave
  it out if the project already has `.clj-kondo/imports/reagent/reagent/config.edn`.
- Inside the two excluded calls clj-kondo no longer reports any unresolved symbol, so a
  misspelled name there shows up only as the compiler warning `Use of undeclared Var`.

## An existing app, or another version

- Before writing code, check the version in the project's `deps.edn`, the aliases it uses and
  what is already registered. Preserve its endpoint names, payloads, route keys and auth
  conventions.
- If the version is not 0.11.0, let that version's source decide. Each jar contains its source
  under `bangmod/`:

```text
~/.m2/repository/io/github/bangmodcloud/<artifact>/<version>/<artifact>-<version>.jar
```

- [upgrading.md](app/upgrading.md) lists what each version changed.
