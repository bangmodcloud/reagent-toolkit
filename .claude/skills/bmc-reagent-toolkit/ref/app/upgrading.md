# Upgrade from an older version

Aliases: `http` = `bangmod.http-api.core`, `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `router` = `bangmod.router.core`, `dtable` = `bangmod.datatable.core`.

What changed between versions, and what still applies in an app that stays on an older one. Read
it when the project's `deps.edn` names a version other than 0.11.1, or when you move an app up.
All libraries share one version number.

## What each version changed

Each row says what was different **before** the version named. Upgrading across a row means
making its change. In an app that stays below it, the old behavior still applies.

| Before | Change |
| --- | --- |
| 0.2.0 | Route tables written as a vector of pairs were compiled wrongly. `form-api/get-form-display-error` returned a reaction to deref. A failed request wiped the last good `:data`. The SSE `:events` option did not exist. |
| 0.3.0 | `http/execute` returned a channel and `http/raw-execute` did not exist. Replace takes on `execute` with `raw-execute`. A stream was opened with `http/subscribe` only, and its handle could not be dereferenced. |
| 0.4.0 | `form/make-api` was removed. Use `form-api/*` functions with the form first, and `form/create-form-submission` for the handler. The macro, `form-api/start-submission`, `form/get-form` and `http/set-auth-token-injector!` did not exist. |
| 0.5.0 | The `:body` option and `http/set-unauthorized-handler!` did not exist. |
| 0.5.1 | The modules bring Reagent 2. A project pinned to Reagent 1 moves up. |
| 0.6.0 | Streams authenticate with the `Authorization` header, not `?access_token=`. Update the server and CORS. A stream did not tell a 401 from a lost connection, and `:on-error` always got `"connection lost"`. |
| 0.7.0 | Late HTTP answers could overwrite newer ones. Code that read two concurrent calls from one reaction needs a `raw-execute` channel for each. |
| 0.8.0 | `router/match-path` did not exist. |
| 0.9.0 | Streams shared one state per endpoint, and an HTTP reaction could start with an earlier answer. See below. |
| 0.9.1 | Forms skipped `false` as if it were nil. See below. |
| 0.10.0 | `reagent-datatable` did not exist. |
| 0.10.1 | `reagent-datatable` counted pages from 0. See below. |
| 0.11.0 | `form-api/reset-form` did not exist. A form is cleared by changing the component's `:key`. |
| 0.11.1 | `reagent-graphql-api` did not exist. Nothing else changed. See [setup.md](../setup.md). |
| The first release after 0.11.1 | `graphql-api` worked only with servers that speak the older websocket protocol, `graphql-ws`. With `:sub-protocol "graphql-transport-ws"` the server closed the connection. See [spec.md](../graphql-api/spec.md). |

When the app stays on its version, let that version's source decide. Each jar contains it, under
`~/.m2/repository/io/github/bangmodcloud/<artifact>/<version>/`.

## Across 0.9.0: reactions and streams start empty

- Remove atoms filled from `:on-message`, and any `:message-count`, `:error` or old value noted
  at mount to skip leftovers. Every reaction and handle starts empty from 0.9.0 on.
- Change `(nil? @stream)` to a `:message-count` test. From 0.9.0 a handle derefs to a full state
  map from the start, so the nil test never shows loading.
- Never compare counts across streams. `:message-count` starts at 0 for every stream that
  `execute` or `subscribe` opens. A reconnect does not reset it.
- A remounted HTTP view shows loading again, not the last answer. To show the last answer at
  once, whoever it was fetched for, read `(http/get-data-reaction api ep)`.
- Shared SSE state, which `get-data-reaction` and app-db read, shows the newest stream still open
  and is nil once none is. A component that opens a stream only while that state is empty
  reopens it in a loop. Pass the handle's value down instead.

## Across 0.9.1: `false` is a value in a form

- Before 0.9.1, a box with an initial `true` could not be unticked on screen, and an initial
  `false` under `:default-value true` submitted `true`. `:value false` in a `register-field`
  config was ignored.
- An app that stays on an older version must keep `true` out of `:initial-values` and
  `:default-value`. Store it with `(form-api/change-field-value f k true)` after `create-form` and
  read `:checked` from `(form-api/get-raw-field-value f k)`.
- After the upgrade that workaround still works. `:initial-values {k true}` replaces it.
- nil still means "not set" and falls back to the initial value, then to `:default-value`.

## Across 0.10.1: datatable pages count from 1

**This is a breaking change in a patch version.** Version 0.10.0 counted pages from 0 in
`create-pagination`, `@pagination`, `(:page @table)`, `set-page!` and the page sent to the server.
The buttons showed the same numbers in both versions. Check every place where code names a page.

| Code written for 0.10.0 | From 0.10.1 |
| --- | --- |
| `(dtable/create-pagination {:page 0})` | Throws. Write `{:page 1}` or leave `:page` out, as 1 is the default. |
| `(dtable/set-page! table 0)` for the first page | `(dtable/set-page! table 1)`. The old number does not throw: 0 still shows the first page, and any other number shows the page before the one it meant. |
| `(inc (:page @table))` shown to people | Drop the `inc`. |
| `{:params @pagination}` | Sends `page=1` for the first page. For a server that counts from 0, such as Spring Data, send `(dec (:page @pagination))`. |
| An offset of `(* page page-size)` | `(* (dec page) page-size)`. |
| A pagination component that counts from 0, such as react-paginate | `:force-page (dec page)` in, and `(dtable/set-page! table (inc n))` out. |
| A pagination component that counts from 1 | No conversion any more. |

- **`(dtable/set-page! table 0)` does not throw after the upgrade.** 0 still shows the first page,
  and any other old number shows the page before the one it meant. `{:params @pagination}` does
  not throw either. It sends `page=1` for the first page, so a server that counts from 0, such as
  Spring Data, needs `(dec (:page @pagination))`.
- The row `index` in `dtable/table-rows` counts from 0 in both versions. It is a position in the
  list.
- An app that stays on 0.10.0 keeps `{:page 0}` and `(dtable/set-page! table 0)` for the first
  page, and a server or component that counts from 0 needs no `dec` or `inc` there.

## Check

- After the upgrade, search the code for `:on-message`, `(nil? @`, `:page 0`, `set-page!` and
  `(inc (:page` and judge each hit against the sections above.
- Compile and test with the consuming project's own build.
