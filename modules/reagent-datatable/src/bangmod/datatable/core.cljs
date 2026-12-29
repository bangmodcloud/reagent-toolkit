(ns bangmod.datatable.core
  "Pagination for a table whose markup you write yourself, over a list that is loaded or one
   that the server cuts into pages. Pages are 0-based in every function and option, and shown
   1-based. Nothing here needs the number of pages or rows, so no server has to count them."
  (:require [bangmod.datatable.check :refer [check]]
            [bangmod.datatable.page :as page]
            [bangmod.datatable.rows :as rows]
            [bangmod.datatable.server :as server]
            [reagent.core :as r])
  (:require-macros [bangmod.datatable.core]))

;; What `create` returns. `a-view` is a reaction of a view as `bangmod.datatable.page` has it.
(deftype Table [pagination a-view row-key]
  IDeref
  (-deref [_] (select-keys @a-view [:rows :page :page-size :has-next?])))

(defn- check-table [x]
  (check (instance? Table x) "a table from dtable/create" x))

(defn- check-page-size [x]
  (check (and (integer? x) (pos? x)) "a page size that is a positive integer" x))

(defn- check-row-fetcher
  "A map or a vector could be called too, but would find nothing: it is options or a path given
   by mistake."
  [x]
  (check (and (ifn? x) (not (coll? x)))
         "a :row-fetcher that is a function, such as #(:orders (:data %))" x))

(defn create-pagination
  "Which page is shown and how many rows it has. Derefs to `{:page :page-size}`. For the
   arguments of a call in `serverside-data`, and for `create`.

   opts:
     :page      - the page to start on, 0-based (default 0)
     :page-size - rows per page (default 10)"
  [{:keys [page page-size]}]
  (server/pagination
    {:page      (let [page (if (nil? page) 0 page)]
                  (check (and (integer? page) (not (neg? page))) "a page that is 0 or more" page))
     :page-size (check-page-size (if (nil? page-size) 10 page-size))}))

(defn ^:no-doc load-pages
  "The runtime `serverside-data` expands into."
  [read-args call]
  (server/server-data read-args call))

(defn create
  "A table over `:data`, showing one page of it at a time. Create it once per component, in
   `r/with-let` or in the outer `let` of a form-2 component.

   opts:
     :data        - what the rows are in: a value, or anything derefable that holds one, such as
                    a reaction, a Reagent atom or what `bangmod.http-api.core/execute` returns.
                    Or what `serverside-data` returns, whose rows are one page and shown as they
                    are. nil is no rows.
     :row-fetcher - fn of that value, dereferenced, returning the rows (default `identity`). Use
                    #(:data %) for a response, which is what `execute` and `serverside-data`
                    hold. Not called with nil, and may return nil for no rows. Anything else that
                    is not a collection of rows throws when the table is read. For
                    `serverside-data` it has to return every row of the page, as their number
                    tells whether there is a next one.
     :pagination  - from `create-pagination`. Required with `serverside-data`.
     :page-size   - rows per page (default 10), instead of a :pagination
     :row-key     - fn of a row returning its React key (default :id). A row it returns nil for
                    is keyed by its index.

   Deref it for `{:rows <this page's rows> :page :page-size :has-next?}`. For a loaded list
   `:page` is always a page that exists, or 0. When the data shrinks it is the last page, and
   the page the user was on comes back when the data does."
  [{:keys [data row-fetcher pagination page-size row-key]}]
  (let [server? (instance? server/ServerData data)]
    (when (and server? (nil? pagination))
      (throw (ex-info (str "datatable: data from serverside-data needs the :pagination that its"
                           " call reads, e.g. {:data users :row-fetcher #(:data %) :pagination"
                           " pagination}")
                      {})))
    (when (and (some? pagination) (some? page-size))
      (throw (ex-info (str "datatable: give the :page-size to create-pagination, not to create,"
                           " when there is a :pagination")
                      {:page-size page-size})))
    (let [pagination (if (nil? pagination)
                       (create-pagination {:page-size page-size})
                       (check (instance? server/Pagination pagination)
                              "a :pagination from dtable/create-pagination" pagination))
          fetcher    (if (nil? row-fetcher) identity (check-row-fetcher row-fetcher))
          a-shown    (when server? (.-a-shown ^server/ServerData data))
          value      (if server? (r/reaction (:response @a-shown)) data)
          ;; On its own, so that the fetcher runs again when something it reads has changed and
          ;; not for another page or size.
          a-rows     (r/reaction (rows/fetch (if (satisfies? IDeref value) @value value) fetcher))
          a-view     (if server?
                       (r/reaction
                         (let [shown @a-shown]
                           ;; Brings `a-rows` up to date with `shown`, which it follows through
                           ;; this. Without it these could be the rows of the page before.
                           @value
                           (page/server-view @a-rows {:wanted   @pagination
                                                      :shown    (:pagination shown)
                                                      :loading? (:loading? shown)})))
                       (r/reaction (page/view @a-rows @pagination)))]
      (when server?
        (server/follow! data pagination))
      (->Table pagination a-view (or row-key :id)))))

(defn set-page!
  "Shows page `n`, 0-based. In a loaded list a page past the end shows the last one, until there
   is more data. From a server it is an empty page."
  [table n]
  (let [pagination (.-pagination ^Table (check-table table))]
    (check (integer? n) "a page that is an integer" n)
    (server/move! pagination #(assoc % :page (max 0 n))))
  nil)

(defn set-page-size!
  "Shows `n` rows per page, on the page that holds the first row now visible."
  [table n]
  (let [{:keys [rows page]} (server/untracked #(deref (.-a-view ^Table (check-table table))))]
    (check-page-size n)
    ;; With rows it is the page they are on. Without any, the one to come back to.
    (server/move! (.-pagination ^Table table)
                  #(page/resize (cond-> % (seq rows) (assoc :page page)) n)))
  nil)

(defn ^:no-doc render-rows
  "The runtime `table-rows` expands into. Not lazy: a deref in `render-row` counts only while
   the component renders."
  [table render-row]
  (let [{:keys [rows first-index]} @(.-a-view ^Table (check-table table))
        row-key (.-row-key ^Table table)]
    (doall
      (map-indexed (fn [i row]
                     (let [index (+ first-index i)]
                       (rows/with-key (render-row row index) (row-key row) index)))
                   rows))))

(defn- step
  "The button to the previous or the next page. A <button>, because reagent-router takes over
   clicks on anchors, and of type \"button\", because the default one submits the form around it."
  [{:keys [label disabled? busy? on-click]} content]
  [:li.page-item {:class (when disabled? "disabled")}
   [:button.page-link {:type          "button"
                       :aria-label    label
                       :aria-disabled (when busy? "true")
                       :disabled      disabled?
                       :on-click      on-click}
    content]])

(defn pagination
  "Previous, the number of the page, and Next. Renders nothing while there is only one page. The
   class names are Bootstrap 5's; no CSS comes with it.

     [dtable/pagination table]
     [dtable/pagination table {:class \"pagination-sm\"}]

   options:
     :prev-label, :next-label - default \"Previous\" and \"Next\"
     :class                   - added to the `ul`"
  ([table] (pagination table nil))
  ([table {:keys [prev-label next-label class]
           :or   {prev-label "Previous" next-label "Next"}}]
   (let [a-view (.-a-view ^Table (check-table table))
         {:keys [page has-next? loading? visible?]} @a-view]
     (when visible?
       [:nav {:aria-label "Pagination"}
        [:ul.pagination {:class class}
         [step {:label     "Previous page"
                :disabled? (zero? page)
                :on-click  #(set-page! table (dec (:page @a-view)))}
          prev-label]
         [:li.page-item.active
          [:span.page-link {:aria-current "page"} (inc page)]]
         ;; Whether there is a next page is not known while one loads. The button does nothing
         ;; then, but is not `disabled`, which would take the keyboard focus from it on every
         ;; click. The view is read again on a click, as it may have changed since the render.
         [step {:label     "Next page"
                :disabled? (not (or has-next? loading?))
                :busy?     loading?
                :on-click  #(let [{:keys [page has-next?]} @a-view]
                              (when has-next? (set-page! table (inc page))))}
          next-label]]]))))
