# Page through a list that is loaded at once

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

Use this when the server returns the whole list in one response: the table shows it one page at a
time, with loading, error and empty states. Here `GET /api/users` returns a JSON array such as
`[{"id": 1, "name": "Ada", "age": 36}]`.

```clojure
(http/defapi :users {:base-url "/api"}
  {:all {:uri "/users"}})

(defn user-table []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data users :row-fetcher #(:data %) :page-size 20})]
    (let [{:keys [data error] :as response} @users]
      [:<>
       (cond
         (nil? response)
         [:p "Loading…"]

         (and error (nil? data))
         [:div
          [:p {:role "alert"} "Could not load users."]
          [:button {:type "button" :on-click #(http/execute :users :all)} "Retry"]]

         (empty? (:rows @table))
         [:p "No users."]

         :else
         [:<>
          (when error [:p "Could not refresh. This list may be out of date."])
          [:table.table
           [:thead [:tr [:th "#"] [:th "Name"] [:th "Age"]]]
           [:tbody
            (dtable/table-rows table [{:keys [name age]} index]
              [:tr [:td (inc index)] [:td name] [:td age]])]]])
       [dtable/pagination table]])))
```

| Option of `create` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The reference that holds the rows, **not its value**: what `http/execute` returned, a reaction or a Reagent atom. Or a plain collection for rows that never change. nil is no rows. |
| `:row-fetcher` | No | `identity` | Function of what `:data` holds, dereferenced, that returns the rows. |
| `:page-size` | No | `10` | Rows per page, a positive integer. |
| `:row-key` | No | `:id` | Function of a row that returns its React key, different for every row. |

| `:data` holds | `:row-fetcher` |
| --- | --- |
| A response: what `http/execute` returned | **`#(:data %)`** |
| A response whose body wraps the rows, `{"orders": […]}` | `#(:orders (:data %))` |
| The rows themselves: a vector, or a reaction or Reagent atom of rows | Leave it out |
| Another map, `{:rows […]}` | `:rows` |

## Rules

- **Setup calls go in the `r/with-let` bindings**: `http/execute` and `dtable/create`. In the body
  they run on every render. That sends a request each time and makes a new table, so every click
  lands on page 1 again.
- **Pass the reference, `{:data users}`.** `{:data @users}` is fixed at what the value was then,
  usually nil, and the table stays empty. Deref in the body, `@users` and `@table`. A deref in a
  binding reads the value once. Do not copy the response into another atom or app-db first.
- A response without a `:row-fetcher` throws in the render that reads the table:
  "datatable: the rows must be a collection". So does a fetcher that returns a map, a string or a
  number. It is not called with nil and may return nil, as `#(:data %)` does for a failed request.
- **Leave `:row-fetcher` out when `:data` holds the rows themselves**: a vector, or a reaction or
  Reagent atom of rows. `#(:data %)` would look for `:data` in a sequence, find nil, and the table
  would stay empty.
- Rows without an `:id` need `:row-key`, such as `{:row-key :employee-id}`. Without it they are
  keyed by their index, and state inside a row stays with the position instead of the record. The
  key must be different for every row, or React warns about duplicate keys. Do not add
  `^{:key …}` to the row. A key that the body sets wins over `:row-key`.
- Loading is `(nil? @users)`. To the table nil, a failure and `[]` are all no rows, so test the
  response first and `(:rows @table)` after it.
- A request needs no cleanup. `(finally (http/unsubscribe! users))` does nothing for it, so it may
  stay or go. An SSE handle as `:data` needs that `finally`, and it is never nil: its loading test
  is `(zero? (:message-count @stream))`. See [live-table.md](live-table.md).
- Retry by calling `execute` again in a handler. `users` follows every later request to its
  endpoint, so the view updates. After a failed refresh the last good `:data` stays beside
  `:error`.
- Keep `[dtable/pagination table]` outside the `cond`, together with a filter input or a page-size
  select. The pagination renders nothing while there is only one page. Its buttons carry
  Bootstrap 5 class names, and no CSS ships with the library. An input inside a branch
  disappears with the rows, and nobody can change it back.
- **Pages count from 1.** `(:page @table)` is 1 on the first page, and `(dtable/set-page! table 1)`
  goes there. Version 0.10.0 counted from 0.
- `index`, the optional second name in the binding, is the row's position in the whole list,
  counted from 0. `(inc index)` numbers the rows across pages.
- The body of `table-rows` runs in the calling component's render, so a deref in it re-renders the
  whole component. For state of its own a row returns a component, `[user-row user]`. For two
  `:tr` per row return a fragment, `[:<> [:tr …] [:tr …]]`.
- The bindings do not run again when the component's arguments change, so a table for another id
  keeps the first list. Key the component: `^{:key id} [team-table id]`.
- When the list shrinks, the last page that exists shows. The page the user was on comes back
  with the rows, so a moment of nil data does not lose it.
- A plain `clojure.core/atom` as `:data` is read but triggers no update. Use `r/atom`.
- The outer `let` of a form-2 component works in place of `r/with-let`.
- There is no sorting, column definition, column filter or row selection. Do not invent options
  for them. To filter read [client-filter.md](client-filter.md), and for a page-size select
  [page-controls.md](page-controls.md).

## Check

- nil data: the loading text shows until the first answer.
- A failed request: the error and Retry show, and Retry loads the list.
- Compile and test with the consuming project's own build.

For a record count, a page count or a button for the last page, read [total.md](total.md).
