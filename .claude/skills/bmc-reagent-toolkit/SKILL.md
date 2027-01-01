---
name: bmc-reagent-toolkit
description: Guide to the reagent-toolkit libraries bangmod.form, bangmod.http-api, bangmod.graphql-api, bangmod.router and bangmod.datatable (io.github.bangmodcloud/reagent-form, reagent-http-api, reagent-graphql-api, reagent-router, reagent-datatable). Use it whenever you write, review, debug or migrate ClojureScript in an app that depends on them, even for a small change. It covers forms and validation, form submissions, HTTP requests, SSE streams, GraphQL queries, mutations and subscriptions over HTTP or a websocket, login sessions and tokens, routes and links, and data tables with pagination, filters or server-side pages. Read it before the first line of such code, because these libraries have rules that general Reagent knowledge gets wrong.
---

# reagent-toolkit for Reagent apps

This file is an index and nothing more. It holds no API and no rules, so it is not enough to
write or review code.

For every topic the task touches, open the file and read it from its first line to its last.
Then write the code. The files are short, and each one is complete for its topic: it has its own
example and every rule that decides whether that example works. A file you skip is a detail you
miss.

- A page often touches several topics. A table with a search form that loads from an API takes a
  table file and a form file.
- When a file opens with a `Uses:` line, the helpers it names are defined in the file it links.
  Read that file too.
- The `api.md` files and the lists of error texts are for looking something up. Read the task
  file first. It does not need them.

The files describe version 0.11.0. `bangmod.graphql-api` is newer: it needs a later version, and its
files describe the first one that has it. Paths are relative to this file.

## Start here

- [Set up the libraries: dependencies, aliases, required namespaces, clj-kondo](ref/setup.md)

## Tables with pages: `bangmod.datatable.core`

- [Table over a list that is loaded at once](ref/datatable/client-table.md)
- [Filter a loaded list](ref/datatable/client-filter.md)
- [Pages cut by the server, with filters](ref/datatable/server-pages.md)
- [Record count, page count and a last-page button](ref/datatable/total.md)
- [Page buttons, page size and another pagination component](ref/datatable/page-controls.md)
- [Table over a list that an SSE stream keeps current](ref/datatable/live-table.md)
- [Every call and option](ref/datatable/api.md)
- [Table error texts and symptoms](ref/datatable/troubleshooting.md)

## HTTP requests and SSE streams: `bangmod.http-api.core`

- [Declare endpoints, send params, upload a file](ref/http-api/endpoints.md)
- [Show an HTTP response: loading, error, retry, refresh, a new query](ref/http-api/http-view.md)
- [Send a command and read its own result](ref/http-api/commands.md)
- [Show live updates from a stream](ref/http-api/sse-view.md)
- [What the SSE server must send, and reconnects](ref/http-api/sse-server.md)
- [Send a token and handle 401](ref/http-api/auth.md)
- [Read an endpoint's state without sending a request](ref/http-api/shared-state.md)
- [Every call and what it returns](ref/http-api/api.md)
- [HTTP and SSE error texts and symptoms](ref/http-api/troubleshooting.md)

## GraphQL: `bangmod.graphql-api.core`

- [Declare an API: spec, options, what the server needs](ref/graphql-api/spec.md)
- [Show the answer of a query: loading, error, retry, refresh, a search](ref/graphql-api/query.md)
- [Send a mutation and read its own result, also from a form](ref/graphql-api/mutation.md)
- [Show live data from a subscription](ref/graphql-api/subscription.md)
- [Tokens, a change of user and sign-out](ref/graphql-api/auth.md)
- [One answer that views far apart read by its name, and `:query-id`](ref/graphql-api/by-name.md)
- [Websocket status, reconnects and pings](ref/graphql-api/connection.md)
- [Every call and what it returns](ref/graphql-api/api.md)
- [GraphQL error texts and symptoms](ref/graphql-api/troubleshooting.md)

## Forms: `bangmod.form.core` and `bangmod.form.api`

- [Create a form with validated fields, or an edit form loaded from the server](ref/form/basic-form.md)
- [Submit a form, or run a command from a button](ref/form/submission.md)
- [Clear a form, or reset it after a submit](ref/form/reset.md)
- [Displayed, stored and submitted values](ref/form/values.md)
- [Checkbox, radio, select, number, file and picker inputs](ref/form/custom-controls.md)
- [Nested maps and repeating rows](ref/form/nested.md)
- [Hidden fields and wizards](ref/form/conditional-fields.md)
- [Every call](ref/form/api.md)
- [Form error texts and symptoms](ref/form/troubleshooting.md)

## Routes: `bangmod.router.core` and `bangmod.router.views`

- [Write a route table, path params and their types](ref/router/route-tables.md)
- [Read the current route in a page](ref/router/current-route.md)
- [Link to a page and navigate](ref/router/links.md)
- [Start an app without a login: startup order, not-found page, hot reload](ref/router/startup.md)
- [Test routes under Node](ref/router/testing.md)
- [Every call](ref/router/api.md)
- [Route error texts and symptoms](ref/router/troubleshooting.md)

## The whole app

- [Sign in, sign out and refresh the token](ref/app/session.md)
- [Start an app that has a login, and keep signed-out people off its pages](ref/app/startup.md)
- [Test under Node](ref/app/testing.md)
- [Upgrade from an older version](ref/app/upgrading.md)
