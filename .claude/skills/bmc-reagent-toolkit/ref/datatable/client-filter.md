# Filter a loaded list

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`, `str` = `clojure.string`.

Use this when the whole list is loaded in one response and the user narrows it in the browser:
filter the rows in a reaction and give that reaction to `create`. When the server filters, read
[server-pages.md](server-pages.md) instead.

```clojure
(http/defapi :users {:base-url "/api"}
  {:all {:uri "/users"}})

(defn matching-users
  "The users in `response` whose email starts with `text`. All of them for nil or an empty text."
  [response text]
  (filter #(str/starts-with? (str (:email %)) (str text))
          (:data response)))

(defn user-search []
  (r/with-let [users (http/execute :users :all)
               f     (form/create-form :user-search)
               shown (r/reaction (matching-users @users
                                                 (form-api/get-field-display-value f :email)))
               table (dtable/create {:data shown})]
    (let [{:keys [data error] :as response} @users]
      [:<>
       [:input (form-api/register-field f :email
                 {:default-value "" :aria-label "Email starts with"})]
       (cond
         (nil? response)         [:p "Loading…"]
         (and error (nil? data)) [:p {:role "alert"} "Could not load users."]
         (empty? (:rows @table)) [:p "No user matches."]
         :else                   [:table.table
                                  [:thead [:tr [:th "Name"] [:th "Email"]]]
                                  [:tbody
                                   (dtable/table-rows table [{:keys [name email]}]
                                     [:tr [:td name] [:td email]])]])
       [dtable/pagination table]])))
```

By default the table keeps the user's page through a filter change. To start on the first page
after each change, give the input its own `:on-change`:

```clojure
(defn email-filter
  "The filter input of `user-search`, which also goes back to the first page."
  [f table]
  [:input (form-api/register-field f :email
            {:default-value ""
             :aria-label    "Email starts with"
             :on-change     (fn [event]
                              (form-api/change-field-value f :email (.. event -target -value))
                              (dtable/set-page! table 1))})])
```

Render it as `[email-filter f table]` in place of the `:input` above.

| Option of `create` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The reaction of the filtered rows, **not its value**. |
| `:page-size` | No | `10` | Rows per page, a positive integer. |
| `:row-key` | No | `:id` | Function of a row that returns its React key. Pass it when rows have no `:id`. |

## Rules

- **The reaction holds the rows themselves, so leave `:row-fetcher` out.** `#(:data %)` would look
  for `:data` in a sequence, find nil, and the table would stay empty.
- **Build the reaction and the table in the `r/with-let` bindings**, with `execute` and
  `create-form`. In the body they run on every render, which makes a new table on page 1 at every
  keystroke and sends the request again.
- Pass `shown`, not `@shown`. A dereferenced value is fixed at what it was then.
- **Keep the filter input and the pagination outside the `cond`.** In a branch, the input is gone
  when nothing matches and the user cannot change the filter.
- Loading is `(nil? @users)` and an error is in `(:error @users)`. Test the response before
  `(:rows @table)`: to the table, loading, a failure and no match are all no rows.
- The stored page is kept and clamped on read. When a filter leaves fewer pages, the last one that
  exists shows, and clearing the filter returns to the page the user was on.
- To go to the first page instead, call `(dtable/set-page! table 1)` in the same handler that
  changes the filter. **Pages count from 1.** On version 0.10.0 the first page is 0.
- A custom `:on-change` replaces the one that `register-field` makes, so it must store the value
  itself with `form-api/change-field-value`. Without that call the input cannot be typed in.
- Rows without an `:id` need `:row-key`, such as `{:row-key :employee-id}`. Without it they are
  keyed by their index, and state inside a row stays with the position instead of the record.
- `get-field-display-value` is in `bangmod.form.api` (`form-api`), not in `bangmod.form.core`. The
  compiler reports an undeclared var for `form/get-field-display-value`.
- `r/reaction` is the macro in `reagent.core`. `make-reaction` exists only in `reagent.ratom`, so
  `r/make-reaction` fails with "Use of undeclared Var reagent.core/make-reaction".
- The filter value may come from anything the reaction derefs: a form field, a Reagent atom, a
  query parameter of the URL. Values from a `:select` or the URL are strings. `(= 3 "3")` is
  false, so compare with a string or parse first, or the filter matches nothing.
- The reaction runs again when the list or the filter value changes, not for another page.
- With several filters, read them all in the one reaction. There are no column filters to
  configure.
- The bindings do not run again when the component's arguments change, so a table for another
  id keeps the first list. Key the component: `^{:key id} [team-search id]`.

## Check

- Go to the last page, type a filter that leaves fewer pages, then clear it. The last existing
  page shows, then the earlier page comes back. With `email-filter` it is page 1 both times.
- Type a filter that matches nothing. The input stays and the empty text shows.
- Compile and test with the consuming project's own build.

For a count of the matches, a page count or a button for the last page, read [total.md](total.md).
