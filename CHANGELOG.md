# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and the project uses [unified versioning](README.md#design): every module is
released at the same version number.

## [Unreleased]

## [0.11.2] - 2027-01-02

Only `reagent-graphql-api` has changed. Upgrading needs no code changes.

### Added

- **graphql-api:** the newer websocket protocol, which the npm package `graphql-ws` speaks. Choose it
  with `:sub-protocol "graphql-transport-ws"` in `:ws`. The default is still the older one. See
  [What the server needs](docs/graphql-api.md#websocket).

### Changed

- **graphql-api:** re-graph 0.2.3 instead of 0.2.0. Apps that do not set `:sub-protocol` need no
  changes. A message that is not JSON no longer throws an error, and a `ping` from the server is
  answered with a `pong`.

## [0.11.1] - 2027-01-02

This version adds `reagent-graphql-api`. The other four modules are unchanged, so upgrading them
needs no code changes.

### Added

- **graphql-api:** a new module, `reagent-graphql-api`, for GraphQL over HTTP and websockets. It
  brings re-frame and [re-graph](https://github.com/oliyh/re-graph), and works with servers that
  speak the older `graphql-ws` subprotocol. See the [guide](docs/graphql-api.md).
  - It is used like `reagent-http-api`. `defapi` declares an API, and `execute` sends a query, a
    mutation or a subscription and returns something to deref, in the shape
    `{:success? true :data …}` or `{:success? false :error …}`. The names, the order of the
    arguments and `:params` are the same. The guide lists
    [what differs](docs/graphql-api.md#if-you-know-reagent-http-api).
  - Each call has an answer of its own, so two components can show two records of one query side by
    side. `(graphql-api/execute handle)` asks again, and `{:params …}` asks for something else. The
    variable that a component already holds shows the new answer.
  - A subscription follows live data until `unsubscribe!`, which ends this one and never another.
    After a lost connection each subscription starts again by itself, once, and its last data stays
    on the page.
  - `raw-execute` returns a channel with the result of one request, for a mutation in a form. It
    always delivers, after 10 seconds or the `:timeout` in the spec as a failure.
  - Queries, mutations and subscriptions are written as Clojure data. `defapi` throws for a mistake
    in one, naming the query and the field.
  - `set-auth-provider!` adds the token to every query that takes an `:accessToken`, and
    `auth-changed!` keeps the page as it is when the token is refreshed. After a change of user,
    nothing of the user before is sent again.
  - For one answer that many places read by its name there are `graphql-query`, `graphql-mutate`,
    `graphql-subscribe` and `get-data-reaction`. `{:query-id id}` as the first argument keeps an
    answer for each record, and counts the components that share its subscription. `make-api` opens
    the websocket at once.
  - `ws-ready-reaction`, `last-close-reaction` and `online-reaction` show the connection, and
    `reconnect!` opens it at once. Pings keep a quiet websocket open.
- **docs:** the Claude skill covers the new module in `ref/graphql-api/`.

## [0.11.0] - 2026-12-31

`reagent-http-api`, `reagent-router` and `reagent-datatable` are unchanged. Upgrading
`reagent-form` needs no code changes.

### Added

- **form:** `(form-api/reset-form f)` takes a form back to its initial values, for a "Clear" button
  or after a successful submit. Until now an app had to change the component's `:key`. See
  [Reset a form](docs/form.md#reset-a-form).
  - It clears the values, the field errors and the submission error, in groups and arrays at any
    depth. Fields stay registered with their validators.
  - A `FieldArray` forgets which rows were removed and added. Removed initial rows come back in
    their original order, and after a change of the source the rows match the new source.
  - A submission in flight is not cancelled, and a second one cannot start before its result
    arrives.
  - It always returns nil, so it can be the last call of a promise given to `dispatch`.

### Changed

- **docs:** the Claude skill is split into small guides. `SKILL.md` is now only an index, and
  each module has a folder under `ref/` with one short guide for each task, such as
  `ref/datatable/server-pages.md`. Each guide is complete for its task, so Claude reads the one
  or two it needs. The five long files `ref/datatable.md`, `ref/form.md`, `ref/http-api.md`,
  `ref/router.md` and `ref/integration.md` are gone. An app that copied the skill has to delete
  its copy before copying again, or those five files stay behind. The README shows the commands.
  No library code changed.

### Fixed

- **docs:** the form quick start builds its submit handler in the `r/with-let` bindings, beside
  the form, instead of in the render body.
- **docs:** the checkbox example wraps `:checked` in `boolean`. Without it React warned at the
  first click that an uncontrolled input became controlled.
- **docs:** the `registration-report` table said that `:duplicates` lists the names registered
  more than once. That holds only in production. In development the second registration throws,
  so the list is always empty there.

## [0.10.1] - 2026-12-30

**Breaking for `reagent-datatable`, although this is a patch version:** its pages are counted from 1
instead of 0. Check every place where your code names a page.

`reagent-form`, `reagent-http-api` and `reagent-router` are unchanged.

### Changed

- **datatable:** **breaking:** pages are counted from 1 in the API, as they always were on the
  buttons. Before, `create-pagination`, `@pagination`, `(:page @table)` and `set-page!` counted
  from 0, and so did the page sent to the server. What people see stays the same.
  - `(create-pagination {:page 0})` now throws. Write `{:page 1}`, or leave `:page` out, as 1 is
    the default.
  - `set-page!` takes one more than before: `(set-page! table 1)` shows the first page. It does not
    throw for a number written for 0.10.0. 0 still shows the first page, and any other number the
    page before the one it meant.
  - Code that shows `(inc (:page @table))` to people has to drop the `inc`.
  - `{:params @pagination}` sends `page=1` for the first page. For a server that counts from 0,
    such as Spring Data, send `(dec (:page @pagination))`. An offset is now
    `(* (dec page) page-size)`.
  - A pagination component that counts from 0, such as react-paginate, needs
    `:force-page (dec page)` and `(set-page! table (inc n))`. One that counts from 1 no longer
    needs converting.
  - The row `index` in `table-rows` still counts from 0. It is a position in the list.

## [0.10.0] - 2026-12-29

`reagent-form`, `reagent-http-api` and `reagent-router` are unchanged, so upgrading them needs no
code changes.

### Added

- **datatable:** a new module, `reagent-datatable`, for showing a long list one page at a time.
  Its only dependency is Reagent. See the [guide](docs/datatable.md).
  - `create` makes a table over a reaction, a Reagent atom, what `http-api/execute` returns or a
    plain collection. It derefs to the current page's rows, the page, its size and whether there
    is a next one. `:row-fetcher` returns the rows from what `:data` holds. The default is
    `identity`, and what `http-api/execute` returns needs `#(:data %)`.
  - `serverside-data` and `create-pagination` make one over pages that the server cuts. It sends a
    request for each change of page, page size or filter, and needs no count of the rows.
  - `table-rows` renders the rows in markup you write, and gives them their React keys.
  - `pagination` renders Previous, the numbers of the first page and of those around the current
    one, and Next.
  - `:total-fetcher` is an option of `create` for the number of records. With it the table also
    derefs to `:total` and `:page-count`, and `pagination` has a button for the last page. Without
    it nothing is counted.
  - `set-page!` and `set-page-size!`.

## [0.9.1] - 2026-12-17

### Fixed

- **form:** `false` is a value, not a missing one. A field's value fell back from stored to
  initial to `:default-value` with `or`, so `false` was skipped.
  - A field whose initial value or `:default-value` is `true` still displayed `true` after it was
    set to `false`, while `false` was submitted. `get-field-display-value` and the `:value` from
    `register-field` now give `false`.
  - A field with the initial value `false` and `:default-value true` displayed **and submitted**
    `true`. It now keeps `false`.
  - `:value false` in a `register-field` config was ignored. It now overrides the returned prop.

  `nil` still falls back, as before. Code that stored a starting `true` with
  `change-field-value` to get round this keeps working, and can use `:initial-values` instead.

## [0.9.0] - 2026-12-17

### Changed

- **http-api:** every SSE stream has its own state, and its handle derefs to that. Before, all
  streams on an endpoint shared the endpoint's one slot, which closing a stream did not clear.
  So a stream opened for another id, or after another user logged in, showed the previous one's
  last frame until its own arrived, and two streams open on one endpoint showed each other's
  frames. Now `(:data @handle)` is `nil` until that stream's own first frame.
  - `:message-count` counts one stream's frames. It starts at 0 each time `execute` or
    `subscribe` opens a stream; a reconnect does not reset it.
  - The handle derefs to the full state map from the start (`:connected? false`, `:data nil`),
    not to `nil` until the endpoint's first connection opened or failed.
- **http-api:** an `:sse` endpoint's slot, which `get-data-reaction` and `[:_http-api :data]` in
  app-db read, shows the **newest stream still open** on the endpoint and is `nil` when none is.
  Before, it kept the last frame after the stream was closed. A stream that a 401 has ended is no
  longer open: its handle keeps `:error "unauthorized"`, the slot moves on.
- **http-api:** what `execute` returns for a request starts empty. It is `nil` until that request
  has answered, and never shows what the endpoint answered before it. Before, it was the endpoint's
  slot, so a screen opened for another id, or after another user logged in, showed the previous
  answer until its own arrived, and kept showing it if its own request failed. It still follows the
  requests sent to the endpoint later, as before, so a Retry button or a refresh from elsewhere
  reaches it. The slot itself, which `get-data-reaction` and app-db read, is unchanged.

  **Migration** for requests:
  - A screen opened a second time shows its loading state again, not the last answer. To show the
    last answer at once, whoever it was fetched for, read `get-data-reaction`.
  - Remove code that noted the old value at mount (`before @x`) to tell it from the new one. It
    still works, as the old value is now `nil`.

  **Migration** for `:sse` endpoints:
  - A component that renders `(:data @handle)` needs no change if it has a loading state: where
    it used to show the previous stream's frame, it now has `nil`. A loading check on the handle
    itself, `(if @handle ...)` or `(nil? @handle)`, must look at `(:data @handle)` instead.
  - Code that reads the slot must not count on the last frame outliving its stream, and it sees
    `nil` data when a second stream opens on the endpoint, until that one's first frame. Pass the
    handle's value down instead, or keep one stream open in a component that stays mounted. A
    component that opens the stream only while the slot is empty now re-opens it in a loop.
  - Remove code that worked around the shared slot. Copying frames into an atom from
    `:on-message` is no longer needed. Neither is noting `:message-count` right after opening and
    waiting for it to advance, though that still works. A count noted from one stream and
    compared with a later one's does **not** work any more, because the later one starts at 0.

### Fixed

- **http-api:** the error for `raw-execute` on an `:sse` endpoint names the function to use.
- **form:** the request example in the `create-form-submission` docstring and in `docs/form.md`
  has a fallback message. Copied as it was, it reported a network failure as success, and so did
  the quick start in `docs/form.md` when the server answered `"message": null`.

## [0.8.0] - 2026-11-02

### Added

- **router:** `bangmod.router.core/match-path`. `(match-path path)` returns the route the
  registered tables give a path (query string allowed), as
  `{:handler kw :route-params {kw str} :query-params {kw str}}` with both maps `{}` when
  empty, or `nil` when nothing matches. It runs the same match pushy runs on navigation,
  needs only `register-routes` (no `start!`, no `js/window`) and changes no state, so a
  route table can be tested under `:node-test` without reaching into
  `bangmod.router.internal`.
- **router:** `bangmod.router.match`, the pure matching half (tables passed in). Both
  `internal/parse` and `match-path` delegate to it.

### Changed

- **http-api (docs only):** `docs/http-api.md` now lists the public decision functions in
  `bangmod.http-api.retry` (`token-stale-401?`, `session-over-401?`,
  `reload-before-reopen?`), so consumers can see they are supported API.

No behaviour change: `internal/parse`, navigation and `url-for` are unchanged.

## [0.7.0] - 2026-10-30

### Changed

- **http-api:** an endpoint's stored slot — `get-data-reaction`, the reaction `execute`
  returns, and its mirror at `[:_http-api :data]` in app-db — now holds the answer to the
  **latest request sent** to that endpoint ("latest request wins"). Each request is numbered
  per endpoint when it is sent; an answer to a request that a later one has superseded is
  never written into the slot, whether it arrives before or after the later one's. While the
  latest request is in flight the slot keeps its previous value. Previously every answer was
  written when it arrived, so request A answering after request B (a screen switching from
  one id to another) left A's stale answer in the slot as the current value.
  - The channel `raw-execute` returns always delivers that request's own result, superseded
    or not — `raw-execute` callers see no change.
  - The failure rule is unchanged but applies only to the latest request: it keeps the last
    good `:data` and merges `:success? false` and `:error`. A superseded request that fails
    leaves the slot alone.
  - The stale-token retry is the same request and keeps its number.
  - SSE (`subscribe`) is unaffected.

  **Migration:** none for code that reads a request's result off its channel. Code that
  relied on the slot holding whichever answer arrived last — e.g. two concurrent calls to
  one endpoint with different params, both read from the slot — now sees the later-sent
  request's answer; read each result off its own `raw-execute` channel instead.

### Added

- **http-api:** `bangmod.http-api.request` — the request lifecycle (numbering, the
  stale-token retry, writing to the slot and the channel) with the transport passed in, so
  it is unit-tested under `:node-test`.

## [0.6.0] - 2026-09-27

### Changed

- **http-api:** SSE streams (`subscribe`, and `execute` on an `:sse` endpoint) authenticate
  the way requests do: the registered token injector puts the token on the stream's request
  (by default `Authorization: Bearer <token>`), re-read from the provider on every
  (re)open. The token is no longer put in the stream URL.
  **Migration:** SSE routes must authenticate from the Authorization header; the
  `?access_token=` query parameter is no longer sent. Cross-origin, the server's CORS policy
  must allow the `Authorization` and `Last-Event-ID` request headers.
- **http-api:** the stream transport is `fetch` reading the response body, replacing
  `EventSource`. The public API and the handle's state map are unchanged. Because the
  status is now visible: a 401 `token-stale` on open reloads the token (through
  `set-token-stale-handler!`) and re-opens; any other 401 calls `set-unauthorized-handler!`
  once, sets `:error "unauthorized"` and does not re-open; any other failure re-opens on the
  backoff as before. A server `retry:` is honoured as the minimum reconnect delay, and
  re-opens send `Last-Event-ID` once the server has sent an `id:`.
- **http-api:** `:on-error` receives `"HTTP <status>"`, `"connection lost"` or
  `"unauthorized"` (previously always `"connection lost"`).
- **http-api:** `bangmod.http-api.sse/stream-url` no longer takes a `token` argument.
- **http-api:** an `:sse` endpoint's `:with-credentials true` now sends cookies on a
  cross-origin stream (`credentials: "include"`).

### Added

- **http-api:** `bangmod.http-api.sse/parser` + `feed` — a pure WHATWG event-stream parser
  (`(feed state chunk) -> [state events]`), and `sse/response-action` /
  `sse/reconnect-delay`, the transport's decisions as pure functions.

## [0.5.1] - 2026-09-17

### Changed

- Dependency floors raised: `reagent` 1.2.0 → 2.0.1, `re-frame` 1.4.3 → 1.4.7,
  `core.async` 1.6.681 → 1.9.865. The reagent major bump is the one that reaches consumers:
  a project still pinning reagent 1.x will be pulled up to 2.x by these modules' poms.
- Build/test toolchain: ClojureScript 1.12.145, shadow-cljs 3.5.3, tools.build 0.10.14,
  deps-deploy 0.2.5; GitHub Actions bumped to current majors.

## [0.5.0] - 2026-09-17

### Added

- **http-api:** `:body` in the runtime opts of `execute` / `raw-execute` — a prebuilt request
  body sent as-is, for a `js/FormData` multipart upload. It wins over `:params` and the
  endpoint's `:request-format`: no format is applied and no Content-Type is set, so the
  browser writes the multipart boundary itself.
- **http-api:** `set-unauthorized-handler!` — `(fn [result])` called once when a request
  comes back 401 for any reason other than `token-stale` (the session is over, not merely
  out of date), beside delivering the result to the caller. Routing a lapsed session to
  re-authentication lives in one place instead of in every loader. `retry/session-over-401?`
  is the pure predicate behind it.

## [0.4.0] - 2026-09-16

### Added

- **form:** `bangmod.form.core/create-form-submission` — a macro that builds the
  `:on-submit` handler: `(create-form-submission form [form values dispatch] body...)`. The
  body reports the outcome by calling `dispatch` exactly once with `nil` (success), a string
  (the form error) or a promise of either. Anything else — another value, a second call,
  never dispatching, a rejected promise, a throwing body — marks the form failed with the
  error's message and throws. This is now the documented way to submit; `api/handle-submit`
  and the `create-*-submission-result` helpers remain as the lower-level path.
- **form:** `api/start-submission` — the validate-and-mark-submitting gate both submit paths
  share; returns the values map, or `nil` when it refused.
- **http-api:** `set-auth-token-injector!` — `(fn [request token] -> request)` deciding where
  the provider's token goes on a request. The default, `bangmod.http-api.auth/bearer-injector`,
  is the previous behaviour (`Authorization: Bearer`, explicit header wins); `nil` restores it.

### Changed

- **form:** docs and the Claude skill now present `bangmod.form.api` (form as first
  argument) as the one way to call a form.

### Removed

- **form:** `bangmod.form.core/make-api`. It was a map of `bangmod.form.api` functions with
  the form pre-bound; call those directly — `(api/register-field form :email {...})` — and
  build the submit handler with `create-form-submission`.

### Fixed

- **form:** `bangmod.form.core/get-form` now exists — the docs already referred to it, but
  it was only reachable as `bangmod.form.form/get-form`.

## [0.3.0] - 2026-09-15

### Changed

- **http-api:** `execute` now fires the request and returns the endpoint's reaction
  (`raw-execute` + `get-data-reaction`), so a component can `(let [x (execute :api :ep)] ...)`
  and deref `x` in its render fn. The previous channel-returning `execute` is renamed
  `raw-execute` — replace `(a/<! (execute ...))` with `(a/<! (raw-execute ...))`.
- **http-api:** `execute` on an `:sse` endpoint opens the stream (as `subscribe`) and returns
  the subscription handle; that handle now derefs to the stream's latest state, whose latest
  frame also lands under `:data` (alongside `:last-message`), so `(:data @x)` reads the same
  for a request and a stream. `unsubscribe!` is a no-op on anything that isn't a
  subscription, so a `with-let` `finally` can close whatever `execute` returned.

## [0.2.0] - 2026-09-05

### Fixed

- **router:** bidi vector-of-pairs route tables now compile correctly — 0.1.0 silently
  corrupted them (entries dropped, component fns leaked into the table). Malformed tables
  now throw at `register-routes` time with the offending form in the message.
- **form:** `get-form-display-error` returns the error value (0.1.0 returned a reaction the
  caller had to deref — the one bound getter that behaved differently).
- **form:** an `on-submit` that throws, or a wrong submission result, no longer leaves the
  form stuck with `:is-submitting` true — both become a failed submission.
- **form:** the `create-form` error path referenced `cljs.pprint` without requiring it.
- **http-api:** path parameters are percent-encoded, and a param name that is a prefix of
  another (`:id` / `:idx`) can no longer corrupt the substitution.
- **http-api:** a failed `execute` no longer wipes the endpoint's last good data — the
  reaction / re-frame slot keeps `:data`, gains `:error`, and flips `:success?`.

### Changed

- **form:** `register-field` no longer defaults `:placeholder` to `"Enter"` — no
  placeholder unless you pass one.
- **form:** `:initial-values` accepts anything derefable (plain atoms included, not just
  reagent types); submission results may be any core.async read port, not only a channel.
- **http-api:** the extra SSE event names delivered to `:on-message` are configurable via
  `:events` in `subscribe` opts (default `["changed"]`, the previous hardcoded name).
- Registries (`forms`, `api-specs`, route tables) survive hot reload (`defonce`).

### Added

- **router:** `bangmod.router.table` — the pure route-compilation half, unit-tested,
  including the shapes 0.1.0 miscompiled.
- **http-api:** `:with-credentials` endpoint option documented; `defapi` rejects the
  reserved endpoint name `:_options`; `get-data-reaction` throws on an undeclared endpoint
  instead of returning nil.
- `:lib-check` shadow-cljs build compiling every public namespace in CI — the `:test` build
  alone never compiles the reagent-dependent namespaces.

## [0.1.0] - 2026-09-03

### Added

- Initial extraction of `reagent-form`, `reagent-http-api` and `reagent-router`
  into a three-module repo.

[Unreleased]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.11.2...HEAD
[0.11.2]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.11.1...v0.11.2
[0.11.1]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.11.0...v0.11.1
[0.11.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.10.1...v0.11.0
[0.10.1]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.10.0...v0.10.1
[0.10.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.9.1...v0.10.0
[0.9.1]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.9.0...v0.9.1
[0.9.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.5.1...v0.6.0
[0.5.1]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/bangmodcloud/reagent-toolkit/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/bangmodcloud/reagent-toolkit/releases/tag/v0.1.0
