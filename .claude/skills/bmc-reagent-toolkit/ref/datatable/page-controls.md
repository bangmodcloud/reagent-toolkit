# Page buttons, page size and another pagination component

Aliases: `dtable` = `bangmod.datatable.core`, `ReactPaginate` = `"react-paginate$default"`.

Controls for a table that a component made with `dtable/create` in its `r/with-let` bindings: pass
that table to them as an argument. They work the same for a loaded list and for pages from the
server.

```clojure
(defn page-size-select
  "Rows per page. Start the table on one of these sizes."
  [table]
  [:select {:aria-label "Rows per page"
            :value      (:page-size @table)
            :on-change  #(dtable/set-page-size! table (js/parseInt (.. % -target -value) 10))}
   (for [n [10 20 50]]
     ^{:key n} [:option {:value n} n])])

(defn table-controls
  "Goes below the :table, outside any `cond` on the rows."
  [table]
  (let [{:keys [page]} @table]
    [:div
     [page-size-select table]
     [:span "Page " page]
     [:button {:type "button" :disabled (= 1 page) :on-click #(dtable/set-page! table 1)}
      "First page"]
     [dtable/pagination table {:class "pagination-sm"}]]))
```

## `dtable/pagination`

`[dtable/pagination table]` or `[dtable/pagination table options]`. It renders nothing while there
is only one page.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `table` | Yes | | What `create` returned. Anything else throws. |
| `:prev-label` | No | `"Previous"` | Text or hiccup |
| `:next-label` | No | `"Next"` | Text or hiccup |
| `:class` | No | none | Added to the `ul`, such as `"pagination-sm justify-content-end"` |

```text
Without a total, on page 10:    Previous  1  …  7  8  9  [10]  11  Next
With a total, on page 10 of 20: Previous  1  …  8  9  [10]  11  12  …  20  Next
```

- Without a total the numbers are the first page, three before the current one, the current one
  and the next. The next number and Next do the same, and neither is available on the last page.
- With a total they are the first page, five around the current one and the last. A table knows
  its total only with a `:total-fetcher`, see [total.md](total.md).
- A "…" stands for two or more pages and jumps five.
- The markup is `nav > ul.pagination > li.page-item > button.page-link`, with `.active` or
  `.disabled` on the `li` and `aria-current="page"` on the current button. Those are Bootstrap 5
  class names. **No CSS ships with the library.** Without Bootstrap, style them yourself.
- The buttons have the `aria-label`s "Previous page", "Next page", "Page 3", "Back 5 pages" and
  "Forward 5 pages". The `nav` has "Pagination".
- The buttons are `type="button"`, so they do not submit a form around them, and the router
  ignores them.
- Leave an option out to get its default. nil does not give it: `{:next-label nil}` is a button
  without text.
- While a server page loads and no total is known, Next has `aria-disabled="true"` and does
  nothing until the page arrives.

## Page and page size

| Call | What `n` is |
| --- | --- |
| `(dtable/set-page! table n)` | Integer, **counted from 1**. Below 1 is page 1. Past the end is the last page of a loaded list, and an empty page from a server. |
| `(dtable/set-page-size! table n)` | Positive integer. The table stays on the page that holds the first row now on screen. |

- **Pages count from 1.** `(dtable/set-page! table 1)` is the first page. A number below 1 does not
  throw and also shows page 1. A number past the end shows the last page of a loaded list, and an
  empty page from a server.
- **Values from a `:select`, an input or the URL are strings. Parse them**, as `page-size-select`
  does. A string throws: "datatable: expected a page size that is a positive integer" or
  "datatable: expected a page that is an integer". nil throws too.
- Keep these controls outside any `cond` on the rows. Inside a branch they disappear with the
  rows, and nobody can change the page or the size back.
- Both take the table, not `@table` or the data, and return nil. Call them from handlers, not
  during render.
- The first size comes from `{:page-size 20}` in `create`, or in `create-pagination` when the table
  has a `:pagination`. Use a size that the select offers.
- With server pages a call that changes the page or the size sends one request. The call inside
  `serverside-data` must send the page size too. Otherwise the server never gets the new size, and
  `set-page-size!` throws "datatable: the arguments of the call in serverside-data are the same"
  when the page number stays the same, as on page 1.
- On version 0.10.0 pages counted from 0: there the first page is `(dtable/set-page! table 0)`.

## Another pagination component

Give the component `(:page @table)` and call `set-page!` with the page it reports. One that counts
from 1 needs no conversion. react-paginate counts from 0, so it needs `dec` in and `inc` out, and
it needs a page count, so the table needs a `:total-fetcher`. Run `npm install react-paginate` and
add `["react-paginate$default" :as ReactPaginate]` to the `:require`.

```clojure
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
```

- Without `$default` in the `:require`, React reports an invalid element type.
- `:force-page` keeps the buttons in step when a filter or `set-page!` changes the page.
- Keep the `when`. react-paginate warns if `:force-page` is past the last page, which even the
  first is when there are no rows. With server pages pass `(dec (min page page-count))`.
- On version 0.10.0, which counts from 0, leave out the `dec` and the `inc`.
