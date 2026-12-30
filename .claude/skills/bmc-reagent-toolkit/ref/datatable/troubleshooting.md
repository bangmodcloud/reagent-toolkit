# Datatable troubleshooting

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.

Find the symptom or the error text, apply the fix, and read the linked file for the whole recipe.
Error texts are quoted from their start, as the library throws them. Search for the first words.

## Error texts

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| `datatable: the rows must be a collection, such as a vector of maps, but got` | `:data` holds a response and there is no `:row-fetcher`, or the fetcher returns the body map. Add `:row-fetcher #(:data %)`, or `#(:orders (:data %))` when the body wraps the rows. The message ends with the fetcher to use. | [client-table.md](client-table.md) |
| `datatable: expected a :row-fetcher that is a function, such as #(:orders (:data %)), got` | A map or a vector was given, such as the path `[:data :orders]`. Write `#(get-in % [:data :orders])`. | [api.md](api.md) |
| `datatable: expected a :total-fetcher that is a function, such as #(:total (:data %)), got` | The same mistake for the total. | [total.md](total.md) |
| `datatable: the total must be an integer from 0, or nil when it is not known, but got` | The `:total-fetcher` returned the rows, a string or a negative number. Use `count` for a loaded list, and the number that the server sent for server pages. Parse a number that arrives as a string. | [total.md](total.md) |
| `datatable: expected a table from dtable/create, got` | `table-rows`, `pagination`, `set-page!` or `set-page-size!` got the data, the pagination or `@table`. Pass the table. | [api.md](api.md) |
| `datatable: expected a page size that is a positive integer, got` | A string from a `:select` or the URL reached `set-page-size!`, `:page-size` or `create-pagination`. Parse it: `(js/parseInt value 10)`. | [page-controls.md](page-controls.md) |
| `datatable: expected a page that is a positive integer (pages are counted from 1), got` | `(dtable/create-pagination {:page 0})`, as written for version 0.10.0, or a string. The first page is 1, which is also the default. | [server-pages.md](server-pages.md) |
| `datatable: expected a page that is an integer, got` | `set-page!` got a string or nil. Parse it. | [page-controls.md](page-controls.md) |
| `datatable: expected a :pagination from dtable/create-pagination, got` | `:pagination` is a map or `@pagination`. Pass what `create-pagination` returned. | [api.md](api.md) |
| `datatable: data from serverside-data needs the :pagination that its call reads` | `create` got `serverside-data` without `:pagination`. Give it the one the call derefs: `:pagination pagination`. | [server-pages.md](server-pages.md) |
| `datatable: give the :page-size to create-pagination, not to create, when there is a :pagination` | Move `:page-size` into `(dtable/create-pagination {:page-size 20})`. | [server-pages.md](server-pages.md) |
| `datatable: the arguments of the call in serverside-data are the same for` | Thrown by a page button, `set-page!` or `set-page-size!`. The arguments do not deref the pagination: it is read inside the called function, or only the page is sent and the size changed. Pass `@pagination` in, and send page and size. | [server-pages.md](server-pages.md) |
| `datatable: expected the call in serverside-data to return something to deref, as bangmod.http-api.core/execute does, got` | The call returns a channel, as `http/raw-execute` does, a promise or a plain value. Call `http/execute`. | [server-pages.md](server-pages.md) |
| `serverside-data expects a function call, such as (http/execute :users :all {:params @pagination}), got` | A compile error. A `let`, `if`, `->` or `@x` stands where the call belongs. Move it into a function of your own and call that with what the data depends on. | [server-pages.md](server-pages.md) |
| `table-rows expects a binding vector of [row] or [row index], where row may destructure and index is a symbol, got` | A compile error. The binding has `&`, three names, a destructured index, or is missing. | [api.md](api.md) |
| `Use of undeclared Var reagent.core/make-reaction` | `r/reaction` is the macro in `reagent.core`. `make-reaction` exists only in `reagent.ratom`. | [client-filter.md](client-filter.md) |
| `Use of undeclared Var bangmod.form.core/get-field-display-value` | It is in `bangmod.form.api`: `form-api/get-field-display-value`. | [client-filter.md](client-filter.md) |
| clj-kondo reports unresolved symbols in `table-rows` | Add `{:linters {:unresolved-symbol {:exclude [(bangmod.datatable.core/table-rows)]}}}` to `.clj-kondo/config.edn`. | [setup.md](../setup.md) |

## Symptoms

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| Every click returns to page 1, or requests repeat on every render | `create`, `create-pagination`, `serverside-data` or `execute` is in the render body. Move it to the `r/with-let` bindings. | [client-table.md](client-table.md) |
| The table stays empty after the data arrives | `{:data @users}` is fixed at nil. Pass `users`. Or `:data` is a plain `clojure.core/atom`, which triggers no update. Or a `:row-fetcher` such as `#(:data %)` is applied to rows, where it finds nil. | [client-table.md](client-table.md) |
| The table shows the first id's list after the id changed | The `with-let` bindings do not run again. Key the component: `^{:key id} [team-table id]`. | [client-table.md](client-table.md) |
| The loading text never shows, or never goes away, for a stream | An SSE handle is never nil. Test `(zero? (:message-count @stream))`. If frames are sent and it stays 0, the event name is missing from `:events`. | [live-table.md](live-table.md) |
| Connections stay open after leaving the page | An SSE stream is not closed. End its `with-let` with `(finally (http/unsubscribe! stream))`. | [live-table.md](live-table.md) |
| Streams pile up with every page change | An `:sse` endpoint is called inside `serverside-data`. Use a request endpoint there. | [server-pages.md](server-pages.md) |
| The filter input disappears, or there is no way back from a failed page | The input or the pagination is inside a `cond` branch. Put both outside the `cond`. | [server-pages.md](server-pages.md) |
| A filter does not change the server's answer | It is beside `:params` instead of in it, or it is read inside the called function instead of passed as an argument. | [server-pages.md](server-pages.md) |
| The server receives `null` for a filter, as in `status=null` | A GET sends a nil param as the text `null`. Leave entries without a value out of `:params`. | [server-pages.md](server-pages.md) |
| Two tables show each other's rows, or a table shows another view's response | They share one endpoint name, and an HTTP reaction follows every later request to it. Declare the same `:uri` under a second name. | [server-pages.md](server-pages.md) |
| Next is missing although the server has more | The `:row-fetcher` drops rows of the page, so it looks not full. Filter on the server. Or the server sends fewer rows than the page size. Or the `:total-fetcher` counts the rows of one page. | [server-pages.md](server-pages.md), [total.md](total.md) |
| With server pages every row shows on one page, or each page shows the same rows | The server ignores the page or the size: rows from a server are shown as sent. Check the parameter names and whether it counts pages from 0. | [server-pages.md](server-pages.md) |
| A table over `serverside-data` shows one page and never asks for another | `users` is wrapped in a reaction before `create` gets it. Pass what `serverside-data` returned. | [server-pages.md](server-pages.md) |
| Next leads to an empty page | Without a total the table cannot know that an exactly full page is the last. Previous leads back. A `:total-fetcher` stops Next there. | [total.md](total.md) |
| The page after or before the one clicked is active, or the server sends its rows | A server or a component counts pages from 0. Send it `(dec page)` and `inc` what it reports. Not on version 0.10.0, which counts from 0 itself. | [server-pages.md](server-pages.md) |
| There is no button for the last page, or `(:total @table)` is nil | There is no `:total-fetcher`, or it returned nil, as it does for a failed server page. | [total.md](total.md) |
| "0 users" shows beside a load error | `#(count (:data %))` counts a failed request as 0. Print the total inside the branch that has data. | [total.md](total.md) |
| The page buttons do not show | There is only one page, so the component renders nothing. Or they show as bare buttons: no CSS ships, the class names are Bootstrap 5's. | [page-controls.md](page-controls.md) |
| A filter leaves the user on a later page instead of the first | A loaded list keeps the stored page. Call `(dtable/set-page! table 1)` in the handler that changes the filter. | [client-filter.md](client-filter.md) |
| Duplicate key warnings | `:row-key` is not different for every row. | [client-table.md](client-table.md) |
| React reports an invalid element type for react-paginate | The `:require` lacks `$default`: `["react-paginate$default" :as ReactPaginate]`. | [page-controls.md](page-controls.md) |
| An option for sorting, columns, column filters or row selection has no effect | They do not exist. Filter a loaded list in a reaction, and write a checkbox in the row body. | [api.md](api.md) |
