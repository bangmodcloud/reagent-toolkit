# reagent-datatable

Show a long list one page at a time. You write the `[:table …]` markup yourself, and
`reagent-datatable` gives you the rows of the current page and the buttons to move
between pages. Load the whole list at once, or let your server send it page by page.

[Install `io.github.bangmodcloud/reagent-datatable`](../README.md#installation) ·
[Filter](#filter-with-a-form) · [Loading and errors](#loading-errors-and-empty-lists) ·
[Pages from the server](#load-pages-from-the-server) ·
[Number of records](#show-the-number-of-records) ·
[Another pagination component](#use-another-pagination-component) ·
[API reference](#api-reference)

## Quick start

Suppose `GET /api/users` returns a JSON array of users, each with an `id`, `name`,
`email` and `age`. This example also uses [reagent-http-api](http-api.md). Render
`[user-table]` in your app.

```clojure
(ns example.users
  (:require [bangmod.datatable.core :as dtable]
            [bangmod.http-api.core :as http]
            [reagent.core :as r]))

(http/defapi :users {:base-url "/api"}
  {:all {:method :get :uri "/users"}})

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

You should see the first ten users with page buttons below them. The buttons appear
only when there is more than one page.

The `:row-fetcher` is there because `http/execute` puts the body under `:data`.

The `r/with-let` bindings run once per mount and the body on every render, so the request
and the table go in the bindings. They do not run again when the component's arguments
change, so key it by id, as in `^{:key id} [team-table id]`.

The class names are the ones [Bootstrap 5](https://getbootstrap.com/docs/5.3/components/pagination/)
styles. The library ships no CSS, so without Bootstrap you style `.pagination`,
`.page-item` and `.page-link` yourself.

### What can be the data?

Pass `:data` the thing that holds the rows, without dereferencing it. The table then
follows every change.

| `:data` | `:row-fetcher` |
| --- | --- |
| What `http/execute` returns, for a request or a live stream | `#(:data %)` |
| What `serverside-data` returns, for [pages from the server](#load-pages-from-the-server) | `#(:data %)` |
| A reaction or Reagent atom that holds the rows | Not needed |
| A reaction or Reagent atom that holds a map | A function that picks the rows out, such as `:rows` |
| A plain vector or sequence, for rows that never change | Not needed |

A plain request needs no cleanup. For a [live stream](http-api.md#show-live-updates), end
the `with-let` with `(finally (http/unsubscribe! users))`. The outer `let` of a form-2
component works too, except for streams, as it has no step in which to close them.

### Pick the rows with `:row-fetcher`

`:row-fetcher` is a function that receives what `:data` holds, already dereferenced, and
returns the rows. The default is `identity`, for a value that is the rows. You can use any
other function instead.

```clojure
;; The value is the rows: a vector, or a reaction that returns them.
(dtable/create {:data [{:id 1 :name "Ada"}]})

;; A response, with the body under :data. `users` is what http/execute returned.
(dtable/create {:data users :row-fetcher #(:data %)})

;; The server wraps the rows, as in {"orders": […]}.
(dtable/create {:data response :row-fetcher #(:orders (:data %))})
```

- While the value is `nil` the table is empty and the function is not called, so it need
  not handle the time before the first answer. It can return `nil` for no rows, as
  `#(:data %)` does after a failed request.
- When it returns something other than a collection of rows, reading the table throws an
  error that suggests a `:row-fetcher`. You see it when you forget one for a response.
- It runs again when the value changes, or anything else it dereferences. Going to another
  page of a loaded list does not run it.

### Rows

`table-rows` goes inside `:tbody` and runs its body once for each row on the page. The
row can be destructured. A second name receives the row's position in the whole list,
counted from 0.

```clojure
(defn numbered-rows [table]
  [:tbody
   (dtable/table-rows table [{:keys [name email]} index]
     [:tr [:td (inc index)] [:td name] [:td email]])])
```

You don't need to add a React `:key`. It comes from the row's `:id`, or from another
function you pass as `:row-key`. A key you set yourself wins.

## Filter with a form

Filter the rows before they reach the table, in a reaction. This one uses
[reagent-form](form.md) for the search box, and the endpoint from the quick start.

```clojure
(ns example.filtered-users
  (:require [bangmod.datatable.core :as dtable]
            [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [bangmod.http-api.core :as http]
            [clojure.string :as str]
            [example.users]
            [reagent.core :as r]))

(defn filter-users [users {:keys [email-start-with]}]
  (filter #(str/starts-with? (:email %) (str email-start-with))
          (:data users)))

(defn filtered-users []
  (r/with-let [users       (http/execute :users :all)
               filter-form (form/create-form :user-filter)
               form-data   (r/reaction {:email-start-with
                                        (form-api/get-field-display-value filter-form :email)})
               matches     (r/reaction (filter-users @users @form-data))
               table       (dtable/create {:data matches})]
    [:<>
     [:label "Email starts with "
      [:input (form-api/register-field filter-form :email {:default-value ""})]]
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Email"]]]
      [:tbody
       (dtable/table-rows table [{:keys [name email]}]
         [:tr [:td name] [:td email]])]]
     [dtable/pagination table]]))
```

Go to the last page and type a filter that leaves fewer pages. You see the last page
that still exists. Clear the filter and you are back where you were. To start from the
first page instead, call `(dtable/set-page! table 1)` when the filter changes.

`r/reaction` is the short form of `make-reaction`, which lives in `reagent.ratom`.
`get-field-display-value` is in `bangmod.form.api`.

## Loading, errors and empty lists

The table knows only about rows. To it, a request that is still running or has failed
looks like an empty list. Read the request itself to tell them apart. Add this to
`example.users`.

```clojure
(defn user-list []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data users :row-fetcher #(:data %)})]
    (let [{:keys [data error] :as response} @users]
      (cond
        (nil? response)
        [:p "Loading users…"]

        (and error (nil? data))
        [:div
         [:p {:role "alert"} "Could not load users."]
         [:button {:type "button" :on-click #(http/execute :users :all)} "Retry"]]

        (empty? (:rows @table))
        [:p "There are no users yet."]

        :else
        [:<>
         (when error [:p "Could not refresh. This list may be out of date."])
         [:table.table
          [:tbody
           (dtable/table-rows table [user]
             [:tr [:td (:name user)] [:td (:age user)]])]]
         [dtable/pagination table]]))))
```

With a filter, no rows means that nothing matches.

## Change the page and its size

The table starts on the first page with ten rows. Pass `:page-size` to `create` for
another size. To let people choose, call `set-page-size!`. It stays on the page that
holds the first row now on screen.

```clojure
(defn page-size-select [table]
  [:select {:aria-label "Rows per page"
            :value      (:page-size @table)
            :on-change  #(dtable/set-page-size! table (js/parseInt (.. % -target -value) 10))}
   (for [n [10 20 50]]
     ^{:key n} [:option {:value n} n])])
```

A `:select` gives you a string, so parse it. **Pages are counted from 1**, in the API as on
the buttons.

### Page buttons

`[dtable/pagination table]` shows Previous, page numbers, and Next. On page 10 it looks like
this:

```text
Previous   1   …   7   8   9  [10]  11   Next
```

Here 11 and Next do the same thing, and neither is available on the last page. A "…" stands
for two or more pages, and clicking it goes back five.

With only one page the component renders nothing. The buttons have type `button`, so they are
safe inside a form.

Pass [options](#pagination) as a second argument to change the labels or the class, as in
`[dtable/pagination table {:class "pagination-sm"}]`.

There is no button for the last page unless the table knows the
[number of records](#show-the-number-of-records). Counting them is often the slowest part of
a paged query.

## Load pages from the server

When a list is too long to load at once, let the server send only the rows of one page.
Suppose `GET /api/user-search?email-start-with=a&page=1&page-size=10` returns a JSON array
with at most ten users. The server never sends a count, so it never has to run one.

```clojure
(ns example.server-users
  (:require [bangmod.datatable.core :as dtable]
            [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [bangmod.http-api.core :as http]
            [reagent.core :as r]))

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
       (cond
         (nil? response)
         [:p "Loading users…"]

         (and error (nil? data))
         [:div
          [:p {:role "alert"} "Could not load this page."]
          [:button {:type     "button"
                    :on-click #(http/execute :user-search :page
                                             {:params (merge @form-data @pagination)})}
           "Retry"]]

         (empty? (:rows @table))
         [:p "No users here."]

         :else
         [:table.table {:aria-busy loading?}
          [:thead [:tr [:th "Name"] [:th "Email"]]]
          [:tbody
           (dtable/table-rows table [{:keys [name email]}]
             [:tr [:td name] [:td email]])]])
       [dtable/pagination table]])))
```

`create-pagination` holds the page and its size. `serverside-data` wraps the call that
reads them, and `create` takes both.

- **Requests.** The table sends one request when it first shows, and one each time the
  page, the size or the filter changes. A new filter starts again on the first page.
- **While a page loads,** the previous rows stay, and `@users` has `:loading? true`.
- **The last page.** Next is available when a page came back full. If the last page is
  exactly full, Next leads to an empty page, and Previous leads back. That does not happen
  when the table knows the [number of records](#show-the-number-of-records).
- **When a page fails,** the table has no rows and Previous still works. So keep the page
  buttons and the filter outside the `cond`.

### What goes into the call

`serverside-data` takes one function call and follows whatever its **arguments**
dereference. It does not see what the function itself reads, so pass everything the
request depends on. Arguments are compared with `=`, and equal ones send nothing.

`@pagination` is `{:page 1 :page-size 10}`, so the example merges it into `:params`. If
your server counts pages from 0, send it `(dec (:page @pagination))`.

If it uses other names, build the map yourself. Add this to `example.server-users`.

```clojure
(defn offset-and-limit [{:keys [page page-size]}]
  {:offset (* (dec page) page-size) :limit page-size})
```

Then the call takes `{:params (merge @form-data (offset-and-limit @pagination))}`.

### If the server wraps the rows

For a body such as `{"items": […]}`, have the
[`:row-fetcher`](#pick-the-rows-with-row-fetcher) go one key deeper.

```clojure
(dtable/create {:data users :row-fetcher #(:items (:data %)) :pagination pagination})
```

Return every row of the page. The table compares their number with the page size to tell
whether there is a next page, so filtering here would hide Next. Let the server filter.

### Two things to avoid

- **One endpoint for two tables.** The answer to a request reaches
  [everyone who uses its endpoint](http-api.md#switch-projects-or-users), so the tables
  would show each other's rows. Declare an endpoint for each, even with the same `:uri`.
- **A live stream.** Every change would open another one. Use `serverside-data` for
  requests only.

## Show the number of records

A table counts nothing unless you ask it to, so it cannot say which page is the last. Pass
`:total-fetcher`, a function that receives the same value as `:row-fetcher` and returns the
number of records. That adds a button for the last page, a "…" that jumps forward, and
`:total` in `@table`. Add this to `example.users`.

```clojure
(defn counted-users []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data          users
                                     :row-fetcher   #(:data %)
                                     :total-fetcher #(count (:data %))})]
    [:<>
     (when-let [total (:total @table)]
       [:p total " users"])
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Age"]]]
      [:tbody
       (dtable/table-rows table [user]
         [:tr [:td (:name user)] [:td (:age user)]])]]
     [dtable/pagination table]]))
```

`@table` now also has `:page-count`. The library does not print the total, so the words
around it are yours. On page 10 of 20 the pagination looks like this:

```text
Previous   1   …   8   9  [10]  11  12   …   20   Next
```

Each "…" jumps five pages.

When `:data` holds the rows themselves, as in the [filter example](#filter-with-a-form),
`count` is all you need.

```clojure
(dtable/create {:data matches :total-fetcher count})
```

While the value is `nil`, the total is not known and `@table` has neither key. An empty list
counts as 0, also when it is empty because the request failed. To tell those apart,
[read the request](#loading-errors-and-empty-lists).

### Count pages from the server

The server has to send the number, because the rows in its answer are only one page. This is
the JSON that Spring Data sends for a [`PagedModel`](https://docs.spring.io/spring-data/commons/reference/repositories/core-extensions.html):

```json
{
  "content": [{"id": 1, "name": "Ada", "email": "ada@example.com"}],
  "page": {"size": 10, "number": 0, "totalElements": 45, "totalPages": 5}
}
```

Spring reads the page from the parameters `page` and `size`. It counts pages from 0, so the
call sends one less than the table's page. Add this to `example.server-users`.

```clojure
(http/defapi :people {:base-url "/api"}
  {:page {:method :get :uri "/people"}})

(defn people []
  (r/with-let [pagination (dtable/create-pagination {:page 1 :page-size 10})
               people     (dtable/serverside-data
                            (http/execute :people :page
                                          {:params {:page (dec (:page @pagination))
                                                    :size (:page-size @pagination)}}))
               table      (dtable/create
                            {:data          people
                             :row-fetcher   #(get-in % [:data :content])
                             :total-fetcher #(get-in % [:data :page :totalElements])
                             :pagination    pagination})]
    [:<>
     (when-let [total (:total @table)]
       [:p total " people"])
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Email"]]]
      [:tbody
       (dtable/table-rows table [{:keys [name email]}]
         [:tr [:td name] [:td email]])]]
     [dtable/pagination table]]))
```

If your server sends another shape, change the two functions.

- **Cost.** The server has to run a count for every request. Leave `:total-fetcher` out when
  speed matters more than the number.
- **The last page.** Next stops there, also when that page is exactly full.
- **While a page loads,** the last known total stays and the page buttons keep working.
- **Past the end,** for example after records were deleted, the page is empty. Previous goes
  to the last page that exists.
- **When a page fails,** the total is not known. There is no button for the last page until
  another page arrives.

## Use another pagination component

`(:page @table)` is the current page, and `set-page!` takes the page the user picks, so you
can use any other component. One that counts pages from 1 needs no conversion. Most
components also need the number of pages. `@table` has it as `:page-count` when you pass a
[`:total-fetcher`](#show-the-number-of-records).

This example uses [react-paginate](https://github.com/AdeleD/react-paginate) and the
endpoint from the quick start. react-paginate counts pages from 0, hence the `dec` and the
`inc`.

```sh
npm install react-paginate
```

```clojure
(ns example.paginated-users
  (:require ["react-paginate$default" :as ReactPaginate]
            [bangmod.datatable.core :as dtable]
            [bangmod.http-api.core :as http]
            [example.users]
            [reagent.core :as r]))

(defn page-buttons [table]
  (let [{:keys [page page-count]} @table]
    (when (and page-count (< 1 page-count))
      [:> ReactPaginate
       {:page-count               page-count
        :force-page               (dec page)
        :on-page-change           #(dtable/set-page! table (inc (.-selected ^js %)))
        :page-range-displayed     5
        :margin-pages-displayed   1
        :break-label              "…"
        :container-class-name     "pagination"
        :page-class-name          "page-item"
        :page-link-class-name     "page-link"
        :previous-class-name      "page-item"
        :previous-link-class-name "page-link"
        :next-class-name          "page-item"
        :next-link-class-name     "page-link"
        :break-class-name         "page-item"
        :break-link-class-name    "page-link"
        :active-class-name        "active"
        :disabled-class-name      "disabled"}])))

(defn paginated-users []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data          users
                                     :row-fetcher   #(:data %)
                                     :total-fetcher #(count (:data %))})]
    [:<>
     [:table.table
      [:thead [:tr [:th "Name"] [:th "Age"]]]
      [:tbody
       (dtable/table-rows table [user]
         [:tr [:td (:name user)] [:td (:age user)]])]]
     [page-buttons table]]))
```

- Keep the `$default` in the `:require`. Without it React reports an invalid element type.
- `:force-page` keeps the buttons in step when a filter or `set-page!` changes the page.
- Keep the `when`. react-paginate warns when `:force-page` is past the last page, and with
  no rows even the first page is. A page from the server can be past the end too, so pass
  `(dec (min page page-count))` there.
- The class names are the ones Bootstrap 5 styles.

## API reference

Everything is in `bangmod.datatable.core`.

### `create`

`(dtable/create {:data users :row-fetcher #(:data %)})` returns a table.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The rows, or [something that holds them](#what-can-be-the-data). With `nil` the table is empty. |
| `:row-fetcher` | No | `identity` | Any function of what `:data` holds that [returns the rows](#pick-the-rows-with-row-fetcher). What `http/execute` and `serverside-data` return needs `#(:data %)`. |
| `:total-fetcher` | No | | A function of what `:data` holds that returns the [number of records](#show-the-number-of-records), an integer from 0, or `nil` when it is not known. Without it there is no total and no page count. |
| `:pagination` | With `serverside-data` | | What `create-pagination` returned. A loaded list works without it. |
| `:page-size` | No | `10` | Rows per page, a positive integer. Anything else throws, and so does giving it together with `:pagination`, which has its own. |
| `:row-key` | No | `:id` | A function of a row that returns its React key, different for every row. If it returns `nil`, the key is made from the row's index. |

`nil` for an option that is not required is the same as leaving it out.

### `@table`

Dereference a table to read it. A component that does so updates when any of these change.

| Key | What it holds |
| --- | --- |
| `:rows` | A vector of the rows on the current page. While a page loads from the server, the rows that were there before. |
| `:page` | The current page, counted from 1. While a page loads from the server, the page being loaded. |
| `:page-size` | The rows per page. |
| `:has-next?` | Whether there is a next page. With pages from the server and no known total, `true` when the page came back full and `false` while one loads. |
| `:total` | The number of records. Only there while it is known, which takes a [`:total-fetcher`](#show-the-number-of-records). |
| `:page-count` | The number of pages, 0 when there are no rows. Only there together with `:total`. For a loaded list it is counted from the rows, so every page exists. |

### `create-pagination`

`(dtable/create-pagination {:page 1 :page-size 10})` returns a pagination. Dereference it
for `{:page 1 :page-size 10}` as it is now.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:page` | No | `1` | The page to start on, an integer from 1. |
| `:page-size` | No | `10` | Rows per page, a positive integer. |

`nil` gives the default. Anything else throws.

### `serverside-data`

`(dtable/serverside-data (http/execute :users :all {:params @pagination}))` returns data
for `create`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| call | Yes | | A function call that sends one request and returns something to dereference. Special forms and macros such as `if`, `let` and `->` do not compile. [Its arguments](#what-goes-into-the-call) must dereference the pagination, or changing the page throws. |

Dereference it for the response. It is `nil` until the first answer. While a newer
request is out, it is the previous response with `:loading? true` added.

### `table-rows`

`(dtable/table-rows table [row] body)` returns the rendered rows of the current page.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. |
| `[row]` or `[row index]` | Yes | | Names for the row, which can be destructured, and for its position in the whole list, counted from 0. Anything else does not compile. |
| `body` | Yes | | The hiccup for one row. |

`table-rows` is a macro and its body runs in the component that calls it. An atom you
dereference in the body therefore updates that whole component. For rows that update on
their own, or need state of their own, render a component for each row, such as
`[user-row user]`.

If clj-kondo reports unresolved symbols in `table-rows`, add this to `.clj-kondo/config.edn`:
`{:linters {:unresolved-symbol {:exclude [(bangmod.datatable.core/table-rows)]}}}`.

### `pagination`

`[dtable/pagination table {:class "pagination-sm"}]` renders the
[page buttons](#page-buttons), with one for the last page when the table knows the
[number of records](#show-the-number-of-records). The table comes first. The options go in a
map after it, which you can leave out.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. |
| `:prev-label` | No | `"Previous"` | Text or hiccup for the button to the previous page. |
| `:next-label` | No | `"Next"` | Text or hiccup for the button to the next page. |
| `:class` | No | none | Class names to add to the `ul`, such as `"pagination-sm"`. |

To get a default here, leave the option out. `nil` does not give it.

### `set-page!` and `set-page-size!`

`(dtable/set-page! table n)` shows another page. `(dtable/set-page-size! table n)` changes
the rows per page and stays on the page that holds the first row now on screen. Both
return `nil`.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. |
| `n` for `set-page!` | Yes | | The page, an integer counted from 1. Below 1 shows page 1. Past the end shows the last page of a loaded list, and an empty page from a server. |
| `n` for `set-page-size!` | Yes | | A positive integer. |

Any other `n` throws, including `nil` and a number in a string.

### Not included

Sorting, column definitions, column filters and row selection are not included. To filter a
loaded list, use a [reaction](#filter-with-a-form). A checkbox in a row is a checkbox you
write in the body.
