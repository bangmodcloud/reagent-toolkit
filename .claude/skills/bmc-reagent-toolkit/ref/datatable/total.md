# Show the number of records and a button for the last page

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

A table counts nothing by default: `@table` has no total and no page count, and the pagination has
no button for the last page. Give `create` a `:total-fetcher` when one of those is asked for: it
receives the same value as `:row-fetcher` and returns the number of records.

| `:data` holds | `:total-fetcher` |
| --- | --- |
| A loaded response, what `http/execute` returned | `#(count (:data %))` |
| The rows themselves, such as a filter reaction | `count` |
| Pages from the server, what `serverside-data` returned | The number that the server sent, such as `#(get-in % [:data :page :totalElements])`. **Never a `count` of the rows**, which are one page. |

## A loaded list

```clojure
(http/defapi :users {:base-url "/api"}
  {:all {:uri "/users"}})

(defn counted-users []
  (r/with-let [users (http/execute :users :all)
               table (dtable/create {:data          users
                                     :row-fetcher   #(:data %)
                                     :total-fetcher #(count (:data %))})]
    (let [{:keys [data error] :as response} @users]
      [:<>
       (cond
         (nil? response)         [:p "Loading…"]
         (and error (nil? data)) [:p {:role "alert"} "Could not load users."]
         :else                   [:<>
                                  [:p (:total @table) " users"]
                                  [:table.table
                                   [:tbody
                                    (dtable/table-rows table [{:keys [name]}]
                                      [:tr [:td name]])]]])
       [dtable/pagination table]])))
```

For a reaction of filtered rows it is `(dtable/create {:data shown :total-fetcher count})`, and
`(:total @table)` is the number of matches.

## Pages from the server

The server has to count and send the number. The rules for the call and for filters are in
[server-pages.md](server-pages.md). Spring Data sends this JSON for a `PagedModel`, reads the
parameters `page` and `size`, and counts pages from 0:

```text
{"content": [{"id": 1, "name": "Ada", "email": "ada@example.com"}],
 "page": {"size": 10, "number": 0, "totalElements": 45, "totalPages": 5}}
```

```clojure
(http/defapi :people {:base-url "/api"}
  {:page {:uri "/people"}})

(defn people-pages []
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
    (let [{:keys [data error loading?] :as response} @people]
      [:<>
       (when-let [total (:total @table)]
         [:p total " people"])
       (cond
         (nil? response)         [:p "Loading…"]
         (and error (nil? data)) [:p {:role "alert"} "Could not load this page."]
         (empty? (:rows @table)) [:p "No people here."]
         :else                   [:table.table {:aria-busy loading?}
                                  [:tbody
                                   (dtable/table-rows table [{:keys [name email]}]
                                     [:tr [:td name] [:td email]])]])
       [dtable/pagination table]])))
```

A controller that returns a `Page` itself, not a `PagedModel`, puts `totalElements` at the top
level of the body, beside `content`. The fetcher is then `#(get-in % [:data :totalElements])`.
Look at the real response to see which shape the server sends. For any other shape change the two
fetchers.

## Rules

- `:total-fetcher` adds `:total` and `:page-count` to `@table`. The pagination gets a button for
  the last page and a "…" that jumps five pages forward: `1 … 8 9 [10] 11 12 … 20`.
- **With server pages return the number that the server sent, never a `count` of the rows**, which
  are one page. With such a count Next is missing although the server has more.
- **The library does not print the total.** Write the words yourself, as the examples do. "Page 3
  of 7" is `(:page @table)` and `(:page-count @table)`. Pages count from 1.
- The fetcher is not called with nil, so before the first answer the total is not known and both
  keys are missing. It may return nil for not known, which also leaves them out. Read `:total`
  with `when-let`, or inside a branch that has data.
- An empty list counts as 0. That includes a failed request under `#(count (:data %))`, and a
  filter reaction while its request loads or has failed. Print the total inside the branch that
  has data, as `counted-users` does, or "0 users" shows beside the loading text or the error.
- Anything but nil or an integer from 0 throws in the render that reads the table:
  "datatable: the total must be an integer from 0". A number in a string throws too.
- The option itself must be a function. A map or a vector, such as the path `[:data :total]`,
  throws "datatable: expected a :total-fetcher that is a function".
- Setup calls go in the `r/with-let` bindings and `create` gets the references, `users` and
  `people`, not their values. In the body they run on every render and the page is 1 again.
- The pages of a loaded list are counted from its rows, whatever `:total` says, so every page
  that has a button exists.
- With server pages the server has to run a count for every request. Leave `:total-fetcher` out
  when speed matters more than the number.
- With server pages, Next stops at the last page, also when that page is exactly full. Without a
  total it would lead to an empty page.
- While a server page loads, the last known total stays and the buttons keep working.
- With server pages, a page past the end, as after records were deleted, is empty, and Previous
  goes to the last page that exists. A loaded list shows its last page instead.
- A failed server page has no total. The button for the last page is gone until another page
  arrives.
- A pagination component that needs a page count, such as react-paginate, needs this option. See
  [page-controls.md](page-controls.md).
