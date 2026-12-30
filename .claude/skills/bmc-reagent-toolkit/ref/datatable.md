# Datatable reference

`bangmod.datatable.core` as `dtable`, version 0.10.1. Pagination over rows you render yourself, for a
loaded list or pages from the server, and a pagination component. Examples use the aliases from
[SKILL.md](../SKILL.md).

- [Install](#install)
- [API](#api)
- [Canonical table](#canonical-table)
- [Data](#data)
- [Rows and keys](#rows-and-keys)
- [Page state](#page-state)
- [Pagination component](#pagination-component)
- [Pages from the server](#pages-from-the-server)
- [Number of records](#number-of-records)
- [Another pagination component](#another-pagination-component)
- [Filter](#filter)
- [Loading, error and empty](#loading-error-and-empty)
- [Common mistakes](#common-mistakes)

## Install

```clojure
{:deps {io.github.bangmodcloud/reagent-datatable {:mvn/version "0.10.1"}}}
```

Added in 0.10.0. It needs Reagent only and works without the other modules.

## API

**Pages are 1-based in every call and option**, as on the buttons. What counts from 0, such as
Spring Data or react-paginate, needs `(dec page)` in and `(inc n)` out.

**Version 0.10.0 counted pages from 0.** In an app on it the first page is `{:page 0}` and
`(set-page! table 0)`, and a server or component that counts from 0 needs no `dec` or `inc`.

**There is no total and no page count by default**, so that servers do not have to count rows. Add
`:total-fetcher` only when the number is asked for, see [Number of records](#number-of-records).
There is no sorting, and no column definitions, column filters or row selection. Do not invent
options for any of them.

`(dtable/create {:data d})` returns a table. nil for an optional key gives its default.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The rows or a reference to them, see [Data](#data), or what `serverside-data` returned. nil is an empty table. |
| `:row-fetcher` | No | `identity` | Any function of what `:data` holds, dereferenced, that returns the rows. **A response needs `#(:data %)`**, see [Data](#data). |
| `:total-fetcher` | No | | Function of the same value that returns the number of records, an integer from 0, or nil when not known. See [Number of records](#number-of-records). |
| `:pagination` | With `serverside-data` | | What `create-pagination` returned. Optional for a loaded list. |
| `:page-size` | No | `10` | Positive integer. Throws together with `:pagination`, which has its own. |
| `:row-key` | No | `:id` | Function of a row returning its React key, unique in the data. If nil, the key is made from the index. |

`@table` is reactive:

| Key | What it holds |
| --- | --- |
| `:rows` | Vector of the current page's rows. While a server page loads, the previous rows |
| `:page` | Current page, 1-based. While a server page loads, the one being loaded |
| `:page-size` | Rows per page |
| `:has-next?` | Whether there is a next page. From a server without a known total: the page came back full. False while one loads |
| `:total`, `:page-count` | Only there while the total is known, which takes a `:total-fetcher` |

`(dtable/create-pagination {:page 1 :page-size 10})` returns a pagination, which derefs to exactly
that map as it is now. nil gives the default, anything else that does not fit throws.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:page` | No | `1` | Integer from 1. The page to start on |
| `:page-size` | No | `10` | Positive integer |

`(dtable/serverside-data (f arg …))` is a macro that returns data for `create`. It derefs to nil
until the first answer, then to the response, with `:loading? true` added while a newer request is
out.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| call | Yes | | One function call that sends a request and returns something to deref. Macros and special forms (`let`, `if`, `->`) do not compile. |

`(dtable/table-rows table [row] …)` is a macro. It returns the keyed rows of the current page, for
`:tbody`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned |
| `[row]` or `[row index]` | Yes | | `row` may destructure. `index` is 0-based over the whole list, not the page. Anything else fails to compile. |
| body | Yes | | Hiccup for one row |

`[dtable/pagination table options]` renders Previous, page numbers and Next, or nothing when there
is only one page. The numbers are the first page, three before the current one, the current one and
the next: `1 … 7 8 9 [10] 11`. Only a known total adds the last page. `options` is an optional map.
Leave a key out to get its default, as nil does not give it.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. Anything else throws. |
| `:prev-label` | No | `"Previous"` | Text or hiccup |
| `:next-label` | No | `"Next"` | Text or hiccup |
| `:class` | No | none | Added to the `ul`, e.g. `"pagination-sm justify-content-end"` |

`(dtable/set-page! table n)` and `(dtable/set-page-size! table n)` return nil. The second keeps the
first visible row on screen.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned |
| `n` for `set-page!` | Yes | | Integer, 1-based. Below 1 is page 1. Past the end is the last page of a loaded list, and an empty page from a server. |
| `n` for `set-page-size!` | Yes | | Positive integer |

Any other `n` throws, strings and nil included.

## Canonical table

```clojure
(http/defapi :users {:base-url "/api"}
  {:all {:uri "/users"}})

(defn user-table []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data users :row-fetcher #(:data %)})]
    [:<>
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Age"]]]
      [:tbody
       (dtable/table-rows table [user]
         [:tr [:td (:name user)] [:td (:age user)]])]]
     [dtable/pagination table]]))
```

- Setup calls, `create` included, go in `r/with-let` bindings. In the body they would run on every
  render: a new request, and a new table on page 1.
- Deref in the body. A deref in a binding reads the value once. Reactions built there are fine.
- The bindings do not run again when the component's arguments change, so key the component:
  `^{:key id} [team-table id]`.
- **End the `with-let` of an SSE stream with `(finally (http/unsubscribe! stream))`**, as in the
  [SSE view](../SKILL.md#sse-view). Plain HTTP requests need no cleanup.
- The outer `let` of a form-2 component works too, except for streams, as it has no step in which
  to close them.

## Data

`:data` is a reaction, Reagent atom, `http/execute` result, SSE handle or plain collection. Pass
the reference, not its value: `{:data @users}` is fixed at what it was then, usually nil.

`:row-fetcher` receives the dereferenced value and returns the rows. The default is `identity`, and
any function will do:

| `:data` holds | `:row-fetcher` |
| --- | --- |
| A response: `execute`, an SSE handle, `serverside-data` | **`#(:data %)`** |
| A response whose body wraps the rows, `{"orders": […]}` | `#(:orders (:data %))` |
| The rows themselves: a vector, or a reaction or atom of rows | Leave it out |
| Another map, `{:rows […]}` | `:rows` |

- A nil value is no rows, and the fetcher is not called with it. It may return nil for no rows, as
  `#(:data %)` does for a failed request.
- **Throws** in the render that reads the table when it returns a map, string or number, so also
  for a response without a fetcher. The message suggests one.
- It runs again when the value or anything else it derefs changes, not for another page or size of a
  loaded list.
- A plain `clojure.core/atom` is read but does not trigger updates.
- `r/reaction` is a macro in `reagent.core`. `make-reaction` is in `reagent.ratom` only.

## Rows and keys

- Do not add `^{:key …}`. The key comes from `:row-key`, so pass `:row-key :order-id` when rows
  have no `:id`. A `:key` the body sets, in metadata or props, wins.
- The body runs in the calling component's render, so its derefs re-render that component. For
  row-local state return a component, `[order-row order]`.
- For two `:tr` per row return a fragment: `[:<> [:tr …] [:tr …]]`.

## Page state

- For a loaded list the page is clamped on read and the stored one is kept. If a filter leaves
  fewer pages, the last one shows, and clearing the filter returns to the earlier page. A moment of
  nil data does not lose the page either.
- With pages from a server, a filter change goes to the first page by itself.
- To go to the first page on a filter change of a loaded list, call `(dtable/set-page! table 1)` in
  the same handler.
- Parse values from a `:select` or the URL, which are strings:
  `(dtable/set-page-size! table (js/parseInt (.. % -target -value) 10))`.
- Call `set-page!` and `set-page-size!` from handlers, not during render.

## Pagination component

`[dtable/pagination table]`, with the options [above](#api). Markup is
`nav > ul.pagination > li.page-item > button.page-link`, with `.active` and `.disabled` on the `li`.
Those are Bootstrap 5 names. No CSS ships with it. The buttons are `type="button"`, so they do not
submit a form around them, and the router ignores them.

## Pages from the server

The server gets the page and its size and returns only those rows, never a count. Suppose it
returns a JSON array:

```clojure
(http/defapi :user-search {:base-url "/api"}
  {:page {:uri "/user-search"}})

(defn user-pages []
  (r/with-let [pagination (dtable/create-pagination {:page 1 :page-size 10})
               f          (form/create-form :user-pages)
               filters    (r/reaction {:email-start-with (fields/get-field-display-value f :email)})
               users      (dtable/serverside-data
                            (http/execute :user-search :page
                                          {:params (merge @filters @pagination)}))
               table      (dtable/create {:data        users
                                          :row-fetcher #(:data %)
                                          :pagination  pagination})]
    (let [{:keys [data error loading?] :as response} @users]
      [:<>
       [:input (fields/register-field f :email {:default-value "" :aria-label "Email"})]
       (cond
         (nil? response)         [:p "Loading…"]
         (and error (nil? data)) [:p {:role "alert"} "Could not load this page."]
         (empty? (:rows @table)) [:p "No users here."]
         :else                   [:table.table {:aria-busy loading?}
                                  [:tbody
                                   (dtable/table-rows table [{:keys [name]}]
                                     [:tr [:td name]])]])
       [dtable/pagination table]])))
```

- **Only the arguments are followed.** What the function reads inside is not, so pass it in. The
  arguments must deref the pagination, or `set-page!` throws. Equal arguments send nothing.
- **Everything goes inside `:params`.** `(merge @filters {:params …})` puts the filter beside
  `:params`, where `execute` ignores it. For a server with other names build the map yourself:
  `{:params {:limit (:page-size @pagination) …}}`. One that counts pages from 0 needs
  `(dec (:page @pagination))`, and an offset is `(* (dec page) page-size)`.
- One request on mount and one per change of page, size or filter. None from other renders or after
  unmount. A filter change goes back to page 1.
- While a page loads, the previous rows and their `index` stay.
- A failed page has no rows, and Previous still works. **Keep the pagination and the filter inputs
  outside the `cond`.**
- If the last page is exactly full, Next leads to an empty page, unless there is a `:total-fetcher`.
- Retry by calling `execute` with the same arguments in a handler. `@users` follows it.
- If the body wraps the rows, have the `:row-fetcher` go one key deeper. Do **not** put a reaction
  around `users`: the table would page through the one page it holds.

```clojure
(dtable/create {:data users :row-fetcher #(:items (:data %)) :pagination pagination})
```

- **The fetcher must return every row of the page.** `:has-next?` compares their number with the page
  size, so filtering there hides Next. Let the server filter.
- **One endpoint per table.** Two tables on one endpoint show each other's rows, as every HTTP
  reaction follows later requests to its endpoint. The same `:uri` may be declared twice.
- **Never an SSE endpoint.** Each change would open another stream.

## Number of records

Off by default. `:total-fetcher` receives the same value as `:row-fetcher` and returns the number.
It adds `:total` and `:page-count` to `@table`, and to `dtable/pagination` the last page and a "…"
that jumps forward: `1 … 8 9 [10] 11 12 … 20`.
The library does not print the total: write `(when-let [total (:total @table)] [:p total " users"])`.

| `:data` | `:total-fetcher` |
| --- | --- |
| A loaded response | `#(count (:data %))` |
| The rows themselves, such as a filter reaction | `count` |
| Pages from the server | The number in the response, never a `count` of its rows, which are one page |

Spring Data sends `{"content": […], "page": {"size", "number", "totalElements", "totalPages"}}` for
a `PagedModel`, and reads the parameters `page` and `size`. It counts pages from 0:
`{:params {:page (dec (:page @pagination)) :size (:page-size @pagination)}}`.

```clojure
(dtable/create {:data          users
                :row-fetcher   #(get-in % [:data :content])
                :total-fetcher #(get-in % [:data :page :totalElements])
                :pagination    pagination})
```

- The server has to run a count for every request. Leave the option out when speed matters more.
- A nil value or a nil total is not known, and both keys are missing. An empty list counts as 0.
- Anything but nil or an integer from 0 throws in the render that reads the table.
- The pages of a loaded list are counted from its rows, whatever `:total` says.
- With server pages, Next stops at the last page, also when it is exactly full. While a page loads,
  the last known total stays and the buttons work. Past the end, Previous goes to the last page.
- A failed page has no total, and so no button for the last page until another page arrives.

## Another pagination component

Any component works: give it `:page` from `@table` and call `set-page!` with the page it reports.
react-paginate counts from 0, so it needs `dec` in and `inc` out. A 1-based component needs neither.
One that needs a page count needs a `:total-fetcher`, see
[Number of records](#number-of-records). With react-paginate, after
`npm install react-paginate` and `["react-paginate$default" :as ReactPaginate]` in the `:require`:

```clojure
(defn page-buttons [table]
  (let [{:keys [page page-count]} @table]
    (when (and page-count (< 1 page-count))
      [:> ReactPaginate
       {:page-count page-count
        :force-page (dec page)
        :on-page-change #(dtable/set-page! table (inc (.-selected ^js %)))
        :page-range-displayed 5 :margin-pages-displayed 1 :break-label "…"
        :container-class-name "pagination"
        :page-class-name      "page-item" :page-link-class-name     "page-link"
        :previous-class-name  "page-item" :previous-link-class-name "page-link"
        :next-class-name      "page-item" :next-link-class-name     "page-link"
        :break-class-name     "page-item" :break-link-class-name    "page-link"
        :active-class-name    "active"    :disabled-class-name      "disabled"}])))
```

- Without `$default`, React reports an invalid element type.
- `:force-page` keeps the buttons in step when a filter or `set-page!` changes the page.
- Keep the `when`. react-paginate warns if `:force-page` is past the last page, which even the first
  is when there are no rows. With server pages pass `(dec (min page page-count))`.

## Filter

For a loaded list. Filter the rows in a reaction and give that to `create`. It holds the rows
themselves, so it needs no `:row-fetcher`.

```clojure
(defn matching-users [users email]
  (filter #(str/starts-with? (:email %) (str email))
          (:data users)))

(defn user-search []
  (r/with-let [users (http/execute :users :all)
               f     (form/create-form :user-search)
               shown (r/reaction (matching-users @users (fields/get-field-display-value f :email)))
               table (dtable/create {:data shown})]
    [:<>
     [:input (fields/register-field f :email {:default-value "" :aria-label "Email"})]
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Age"]]]
      [:tbody
       (dtable/table-rows table [{:keys [name age]}]
         [:tr [:td name] [:td age]])]]
     [dtable/pagination table]]))
```

## Loading, error and empty

The table shows nil, a failure and `[]` alike, as no rows. Branch on the response, then on
`:rows`:

```clojure
(defn user-list []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data users :row-fetcher #(:data %)})]
    (let [{:keys [data error] :as response} @users]
      (cond
        (nil? response)         [:p "Loading…"]
        (and error (nil? data)) [:p {:role "alert"} "Could not load users."]
        (empty? (:rows @table)) [:p "No users."]
        :else                   [:<>
                                 [:table.table
                                  [:tbody
                                   (dtable/table-rows table [{:keys [name]}]
                                     [:tr [:td name]])]]
                                 [dtable/pagination table]]))))
```

For an SSE handle, loading is `(zero? (:message-count @stream))`.

## Common mistakes

| Symptom | Cause and fix |
| --- | --- |
| Every click returns to page 1, or requests repeat | `create` is in the render body. Move it to the `with-let` bindings. |
| Connections stay open after leaving the page | An SSE stream is not closed. End its `with-let` with `(finally (http/unsubscribe! stream))`. |
| The table stays empty after data arrives | `{:data @users}`. Pass `users`. |
| "the rows must be a collection" | A response without a `:row-fetcher`. Add `#(:data %)`, or `#(:orders (:data %))` when the body wraps the rows. |
| Next is missing although the server has more | The `:row-fetcher` drops rows of the page. Filter on the server. Or the `:total-fetcher` counts the rows of the page. |
| "the total must be an integer from 0" | The `:total-fetcher` returned the rows or a string. Use `count`, or the number the server sent. |
| "expected a table from dtable/create" | The data was passed instead of the table. |
| "expected a page size that is a positive integer" | A string from a `:select`. Parse it. |
| "expected a page that is a positive integer (pages are counted from 1)" | `{:page 0}`, as in 0.10.0. The first page is 1, which is also the default. |
| The next or previous page is active, or the server sends its rows | A server or component that counts from 0. Send it `(dec page)`, and `inc` what it reports. Not on 0.10.0, which counts from 0 itself. |
| "serverside-data expects a function call" | Move the `let`, `if` or `->` into a function and call that. |
| "the arguments of the call in serverside-data are the same" | They do not deref the pagination. Pass it in, not only read it inside the function. |
| "needs the :pagination that its call reads" | Give `create` the same one, `:pagination pagination`. |
| A filter does not change the server's answer | It is beside `:params`, not in it, or read inside the function. |
| `Use of undeclared Var reagent.core/make-reaction` | Use `r/reaction`. |
| Duplicate key warnings | `:row-key` is not unique in the data. |
| clj-kondo reports unresolved symbols | Exclude `(bangmod.datatable.core/table-rows)` the way [integration.md](integration.md#namespaces) does for forms. |
