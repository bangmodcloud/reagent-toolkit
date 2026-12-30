# Pages cut by the server, with filters

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.

Use this when the list is too long to load at once: the server gets the page and its size and
returns only those rows, without counting them. Here
`GET /api/user-search?page=1&page-size=10&email-start-with=a` returns a JSON array of users.

```clojure
(http/defapi :user-search {:base-url "/api"}
  {:page {:uri "/user-search"}})

(defn search-params
  "The query of one page. A filter without a value is left out."
  [{:keys [email]} {:keys [page page-size]}]
  (cond-> {:page page :page-size page-size}
    (seq email) (assoc :email-start-with email)))

(defn user-pages []
  (r/with-let [pagination (dtable/create-pagination {:page 1 :page-size 10})
               f          (form/create-form :user-pages)
               filters    (r/reaction {:email (form-api/get-field-display-value f :email)})
               users      (dtable/serverside-data
                            (http/execute :user-search :page
                                          {:params (search-params @filters @pagination)}))
               table      (dtable/create {:data        users
                                          :row-fetcher #(:data %)
                                          :pagination  pagination})]
    (let [{:keys [data error loading?] :as response} @users]
      [:<>
       [:input (form-api/register-field f :email
                 {:default-value "" :aria-label "Email starts with"})]
       (cond
         (nil? response)
         [:p "Loading…"]

         (and error (nil? data))
         [:div
          [:p {:role "alert"} "Could not load this page."]
          [:button {:type     "button"
                    :on-click #(http/execute :user-search :page
                                             {:params (search-params @filters @pagination)})}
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

## Fit the call to the server

`@pagination` is `{:page 1 :page-size 10}` on the first page. Build `:params` from its `page` and
`page-size`, as `order-params` below does:

| The server | `:params` |
| --- | --- |
| Counts pages from 1, reads `page` and `page-size` | `@pagination` itself |
| Counts pages from 0, reads `page` and `size`, as Spring Data does | `{:page (dec page) :size page-size}` |
| Reads an offset and a limit | `{:offset (* (dec page) page-size) :limit page-size}` |

A body that wraps the rows, such as `{"content": […]}`, changes the `:row-fetcher` and not the
call: `{:data orders :row-fetcher #(:content (:data %)) :pagination pagination}`.

```clojure
(http/defapi :orders {:base-url "/api"}
  {:page      {:uri "/orders"}
   :cancelled {:uri "/orders"}})

(defn order-params
  "GET /api/orders?page=0&size=20&status=PAID. No `status` at all for nil or an empty one."
  [status {:keys [page page-size]}]
  (cond-> {:page (dec page) :size page-size}
    (seq status) (assoc :status status)))
```

With the chosen status in a Reagent atom or a form field, the call is then
`(http/execute :orders :page {:params (order-params @status @pagination)})`. A `:select` as a
form field is in [custom-controls.md](../form/custom-controls.md).

## Rules

- **Setup calls go in the `r/with-let` bindings**: `create-pagination`, `create-form`, the
  reaction, `serverside-data` and `create`. In the body they run on every render, so every click
  lands on page 1 again and requests repeat. Deref in the body, not in a binding.
- **Pages count from 1**, in `create-pagination`, `@pagination`, `(:page @table)` and `set-page!`.
  `{:page 0}` throws. Version 0.10.0 counted from 0, with `{:page 0}` as the first page.
- **Rows from a server are shown as sent, so fit `:params` to the server.** A server that counts
  pages from 0 needs `(dec page)`, as `order-params` sends, or it answers with the next page's
  rows. A server that ignores the page or the size, as under another parameter name, puts the
  same rows on each page or every row on one page. On version 0.10.0 leave the `dec` out.
- **Only the arguments of the call inside `serverside-data` are followed.** A change in what they
  deref sends a request. What the called function reads inside is not seen, so a filter that is
  read there never reloads the table. Pass everything in. The arguments must deref the pagination,
  its page and its size. Otherwise a page button throws
  "datatable: the arguments of the call in serverside-data are the same".
- `serverside-data` takes one function call that returns something to deref, as `http/execute`
  does. A channel from `http/raw-execute`, a promise or a plain value throws. A `let`, `if`, `->`
  or `@x` in its place does not compile. Put such logic into a function of your own and call it.
- **Everything goes inside `:params`.** `(merge @filters {:params @pagination})` puts the filter
  beside `:params`, where `execute` ignores it, and the server never sees it.
- **Leave a filter without a value out of `:params`.** A GET sends a nil param as the text `null`,
  so `{:status nil}` asks the server for the status "null". `search-params` drops nil and `""`.
  A form field is nil until its input has rendered once, so the function that builds the params
  gets nil on the first call and must not call a string function on it.
- Values from a `:select` or the URL are strings. Parse a page or a size before it reaches
  `create-pagination`, `set-page!` or `set-page-size!`, which throw for a string.
- Pass `users` and `pagination` to `create`, not `@users`, which is fixed at nil. `:pagination` is
  the one the call derefs, and `create` throws without it. `:page-size` goes to
  `create-pagination`. `create` throws when it gets both.
- `users` holds a response, so `:row-fetcher #(:data %)` is needed. It must return every row of
  the page. The table compares their number with the page size to tell whether a next page
  exists, so filtering there hides Next. Do not wrap `users` in a reaction either. The table
  would page through the one page it holds.
- Rows without an `:id` need `:row-key`, such as `{:row-key :order-no}`. Do not add `^{:key …}`.
- One request goes out on mount and one per change of page, size or filter. Equal arguments send
  nothing, and neither do other renders or an unmounted table. A filter change goes to page 1 by
  itself, so do not call `set-page!` for it.
- Loading is `(nil? @users)`, which holds until the first answer only. While a later page loads,
  `@users` has `:loading? true`, the previous rows and their `index` stay, and `(:page @table)` is
  the page being loaded. Dim the rows with `loading?`.
- A failed page has no rows, and Previous still works. **Keep the pagination and the filter inputs
  outside the `cond`.** Inside a branch they vanish on a failed or empty page and leave no way
  back. Retry by calling `execute` with the same arguments in a handler. `@users` follows it.
- Without a total, Next is there when a page came back full. If the last page is exactly full,
  Next leads to an empty page and Previous leads back.
- **One endpoint name per table**, used by nothing else. An HTTP reaction follows every later
  request to its endpoint name, whatever the params, so two tables on one name show each other's
  rows. The same `:uri` may be declared under two names, as `:page` and `:cancelled` are above.
- **Never an SSE endpoint.** Every change would open another stream, and nothing closes them.
- `get-field-display-value` is in `bangmod.form.api` (`form-api`), not in `bangmod.form.core`
  (`form`). `r/reaction` is the macro in `reagent.core`. `make-reaction` exists only in
  `reagent.ratom`.
- The bindings do not run again when the component's arguments change. Key the component:
  `^{:key id} [team-orders id]`.

## Check

- Count the requests: one on mount, one per change of page, size or filter, none otherwise.
- Make a page fail. The error shows, the filter stays, and Previous leads back.
- Compile and test with the consuming project's own build.

For a record count, a page count or a button for the last page, read [total.md](total.md).
