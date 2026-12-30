# Datatable API

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`.

Every public call of `bangmod.datatable.core`: its shape, what it returns and what it throws. For
a working table start from [client-table.md](client-table.md) or
[server-pages.md](server-pages.md).

- Requiring `[bangmod.datatable.core :as dtable]` brings the macros `table-rows` and
  `serverside-data` with it. `load-pages` and `render-rows` are what they expand into. Do not call
  those. The module depends on Reagent only and works without the other modules.
- **Pages count from 1** in every call and option. The row `index` counts from 0. Version 0.10.0
  counted pages from 0.
- Run-time errors start with `datatable:`. The two macros report theirs when compiling.
- There is no sorting, column definition, column filter or row selection. Do not invent options
  for them. Filter a loaded list in a reaction. A checkbox in a row is one you write in the body.

## `create`

`(dtable/create {:data users :row-fetcher #(:data %)})` returns a table. Call it once per
component, in an `r/with-let` binding. nil for an optional key gives its default.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The rows, or a reference to them that is **not dereferenced**: a reaction, a Reagent atom, what `http/execute` returned for a request or an SSE stream. Or what `serverside-data` returned. nil is no rows. A plain `clojure.core/atom` is read but triggers no update. |
| `:row-fetcher` | No | `identity` | Function of what `:data` holds, dereferenced, that returns the rows. A keyword works. **A response needs `#(:data %)`.** Not called with nil. May return nil for no rows. With `serverside-data` it must return every row of the page. |
| `:total-fetcher` | No | | Function of the same value that returns the number of records, an integer from 0, or nil when it is not known. Not called with nil. Without it there is no total and no page count. |
| `:pagination` | With `serverside-data` | | What `create-pagination` returned. A loaded list takes one to start on another page than the first. |
| `:page-size` | No | `10` | Positive integer. Throws together with `:pagination`, which has its own. |
| `:row-key` | No | `:id` | Function of a row that returns its React key, different for every row. A row it returns nil for is keyed by its index. |

Both fetchers run again when the value changes, or anything else they deref, and not for another
page or size.

| Thrown by `create` | When |
| --- | --- |
| `datatable: data from serverside-data needs the :pagination that its call reads` | `:data` is from `serverside-data` and `:pagination` is missing |
| `datatable: give the :page-size to create-pagination, not to create, when there is a :pagination` | Both options are given |
| `datatable: expected a :pagination from dtable/create-pagination, got …` | `:pagination` is a map or `@pagination` |
| `datatable: expected a :row-fetcher that is a function, such as #(:orders (:data %)), got …` | A map or a vector, such as a path. The same text with `:total-fetcher` and `#(:total (:data %))` for that option |
| `datatable: expected a page size that is a positive integer, got …` | `:page-size` is a string, 0 or negative |

| Thrown in the render that reads the table | When |
| --- | --- |
| `datatable: the rows must be a collection, such as a vector of maps, but got …` | The rows are a map, a string or a number, as for a response without a `:row-fetcher`. The message ends with a fetcher to use |
| `datatable: the total must be an integer from 0, or nil when it is not known, but got …` | The `:total-fetcher` returned rows, a string or a negative number |
| `datatable: expected the call in serverside-data to return something to deref, as bangmod.http-api.core/execute does, got …` | The call returned a channel, a promise or a plain value |

## `@table`

A component that derefs the table updates when any of these change.

| Key | What it holds |
| --- | --- |
| `:rows` | Vector of the current page's rows. While a server page loads, the rows shown before. |
| `:page` | The current page, counted from 1. For a loaded list always a page that exists, or 1. While a server page loads, the page being loaded. |
| `:page-size` | Rows per page. |
| `:has-next?` | Whether there is a next page. From a server without a known total: true when the page came back full, false while one loads. |
| `:total` | The number of records. Only there while it is known, which takes a `:total-fetcher`. |
| `:page-count` | The number of pages, 0 for an empty list. Only there together with `:total`. For a loaded list it is counted from the rows. From a server it is counted from the total. |

## `create-pagination`

`(dtable/create-pagination {:page 1 :page-size 10})` returns a pagination for `create` and for the
arguments of the call in `serverside-data`. `@pagination` is `{:page 1 :page-size 10}` as it is at
that moment.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:page` | No | `1` | The page to start on, an integer from 1. Otherwise `datatable: expected a page that is a positive integer (pages are counted from 1), got …`. |
| `:page-size` | No | `10` | Positive integer. Otherwise `datatable: expected a page size that is a positive integer, got …`. |

nil gives the default, and `{}` gives both. A string throws.

## `serverside-data`

`(dtable/serverside-data (http/execute :users :all {:params @pagination}))` is a macro that returns
data for `create`. It derefs to nil until the first answer, then to the latest response, with
`:loading? true` added while a newer request is out.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| call | Yes | | One function call that sends a request and returns something to deref, as `http/execute` does on a request endpoint. Its arguments must deref the pagination. A special form, a macro, a deref or interop in its place does not compile: `serverside-data expects a function call, such as (http/execute :users :all {:params @pagination}), got …`. |

- The call is made when a component first shows the data, and again whenever its arguments change.
  Only what the arguments deref is followed. Equal arguments send nothing.
- When something besides the pagination changes the arguments, the table goes to page 1.
- Never an `:sse` endpoint: every call would open another stream.

## `table-rows`

`(dtable/table-rows table [row] body)` is a macro that returns the rendered rows of the current
page, keyed, for `:tbody`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. |
| `[row]` or `[row index]` | Yes | | `row` may destructure. `index` is a symbol for the row's position in the whole list, counted from 0. Anything else does not compile: `table-rows expects a binding vector of [row] or [row index], where row may destructure and index is a symbol, got …`. |
| body | Yes | | Hiccup for one row: one vector, such as `[:tr …]`, a fragment or a component. |

- Each row gets its key from `:row-key`, unless the body sets one in metadata or props. A body
  that returns a seq, as `for` does, gets no key. Return a fragment for several elements.
- The body runs in the calling component's render, so what it derefs updates that component.

## `pagination`

`[dtable/pagination table]` or `[dtable/pagination table {:class "pagination-sm"}]` renders
Previous, page numbers and Next, or nothing while there is only one page. Only a known total adds
the last page. Markup and behavior are in [page-controls.md](page-controls.md).

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. |
| `:prev-label` | No | `"Previous"` | Text or hiccup. |
| `:next-label` | No | `"Next"` | Text or hiccup. |
| `:class` | No | none | Class names added to the `ul`. |

The options map is optional. Leave a key out to get its default, as nil does not give it.

## `set-page!` and `set-page-size!`

`(dtable/set-page! table n)` shows page `n`. `(dtable/set-page-size! table n)` shows `n` rows per
page and stays on the page that holds the first row on screen. Both return nil.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. Anything else throws `datatable: expected a table from dtable/create, got …`, also in `table-rows` and `pagination`. |
| `n` for `set-page!` | Yes | | Integer counted from 1. Below 1 is page 1. Past the end is the last page of a loaded list, and an empty page from a server. Otherwise `datatable: expected a page that is an integer, got …`. |
| `n` for `set-page-size!` | Yes | | Positive integer. Otherwise `datatable: expected a page size that is a positive integer, got …`. |

Strings and nil throw. With server pages both calls, and so the page buttons, throw when the
arguments of the call do not change with the pagination:
`datatable: the arguments of the call in serverside-data are the same for … and …`.
