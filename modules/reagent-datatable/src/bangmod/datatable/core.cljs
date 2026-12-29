(ns bangmod.datatable.core
  "Pagination for a table whose markup you write yourself, over a list that is loaded or one
   that the server cuts into pages. Pages are 0-based in every function and option, and shown
   1-based. The number of rows is not needed, so no server has to count them. A table that is
   given one, with the `:total-fetcher` of `create`, also knows which page is the last."
  (:require [bangmod.datatable.check :refer [check]]
            [bangmod.datatable.page :as page]
            [bangmod.datatable.rows :as rows]
            [bangmod.datatable.server :as server]
            [reagent.core :as r])
  (:require-macros [bangmod.datatable.core]))

;; What `create` returns. `a-view` is a reaction of a view as `bangmod.datatable.page` has it.
(deftype Table [pagination a-view row-key]
  IDeref
  (-deref [_] (select-keys @a-view [:rows :page :page-size :has-next? :total :page-count])))

(defn- check-table [x]
  (check (instance? Table x) "a table from dtable/create" x))

(defn- check-page-size [x]
  (check (and (integer? x) (pos? x)) "a page size that is a positive integer" x))

(defn- check-fetcher
  "A map or a vector could be called too, but would find nothing: it is options or a path given
   by mistake."
  [option example x]
  (check (and (ifn? x) (not (coll? x)))
         (str "a " option " that is a function, such as " example) x))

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
     :data          - what the rows are in: a value, or anything derefable that holds one, such
                      as a reaction, a Reagent atom or what `bangmod.http-api.core/execute`
                      returns. Or what `serverside-data` returns, whose rows are one page and
                      shown as they are. nil is no rows.
     :row-fetcher   - fn of that value, dereferenced, returning the rows (default `identity`).
                      Use #(:data %) for a response, which is what `execute` and
                      `serverside-data` hold. Not called with nil, and may return nil for no
                      rows. Anything else that is not a collection of rows throws when the table
                      is read. For `serverside-data` it has to return every row of the page:
                      unless there is a :total-fetcher, their number tells whether there is a
                      next one.
     :total-fetcher - fn of the same value, returning the number of records, for a table that
                      shows it or a button for the last page. Not called with nil, and may return nil
                      when the number is not known. For `serverside-data` the server has to count
                      and send it. Without this option there is no total and no page count.
     :pagination    - from `create-pagination`. Required with `serverside-data`.
     :page-size     - rows per page (default 10), instead of a :pagination
     :row-key       - fn of a row returning its React key (default :id). A row it returns nil
                      for is keyed by its index.

   Deref it for `{:rows <this page's rows> :page :page-size :has-next?}`, and while the number of
   records is known for `:total` and `:page-count` as well. For a loaded list `:page` is always a
   page that exists, or 0. When the data shrinks it is the last page, and the page the user was
   on comes back when the data does."
  [{:keys [data row-fetcher total-fetcher pagination page-size row-key]}]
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
    (let [pagination    (if (nil? pagination)
                          (create-pagination {:page-size page-size})
                          (check (instance? server/Pagination pagination)
                                 "a :pagination from dtable/create-pagination" pagination))
          row-fetcher   (if (nil? row-fetcher)
                          identity
                          (check-fetcher ":row-fetcher" "#(:orders (:data %))" row-fetcher))
          total-fetcher (when (some? total-fetcher)
                          (check-fetcher ":total-fetcher" "#(:total (:data %))" total-fetcher))
          a-shown       (when server? (.-a-shown ^server/ServerData data))
          a-value       (r/reaction (cond
                                      server?                  (:response @a-shown)
                                      (satisfies? IDeref data) @data
                                      :else                    data))
          ;; Each on its own, so that a fetcher runs again when something it reads has changed
          ;; and not for another page or size.
          a-rows        (r/reaction (rows/fetch @a-value row-fetcher))
          a-total       (when total-fetcher
                          (r/reaction (rows/fetch-total @a-value total-fetcher server?)))
          a-view        (r/reaction
                          (let [shown (when server? @a-shown)]
                            ;; Brings the rows and the total up to date, which both follow the
                            ;; data through this. Without it either could still be from the
                            ;; answer before.
                            @a-value
                            (let [rows  @a-rows
                                  total (when a-total @a-total)]
                              (if server?
                                (page/server-view rows {:wanted   @pagination
                                                        :shown    (:pagination shown)
                                                        :loading? (:loading? shown)
                                                        :total    total})
                                (page/view rows @pagination total)))))]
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

(defn- button
  "One of the page buttons. A <button>, because reagent-router takes over clicks on anchors, and
   of type \"button\", because the default one submits the form around it."
  [{:keys [label disabled? busy? current? on-click]} content]
  [:li.page-item {:class (cond disabled? "disabled" current? "active")}
   [:button.page-link {:type          "button"
                       :aria-label    label
                       :aria-current  (when current? "page")
                       :aria-disabled (when busy? "true")
                       :disabled      disabled?
                       :on-click      on-click}
    content]])

(defn- go!
  "Shows the page that `target` returns for the view. That is read again here, as it may have
   changed since the buttons were rendered, and a page that is not known to exist is not loaded."
  [^Table table target]
  (let [view @(.-a-view table)
        n    (target view)]
    (when (page/reachable? view n)
      (set-page! table n))))

(defn- numbers
  "A button for each page that `page/buttons` has, with a \"…\" for those left out. The buttons are
   keyed by their page, so that the one clicked keeps the keyboard focus when the others around it
   change, and the one of the current page is still a button, which does nothing."
  [table {:keys [page] :as view}]
  (for [x (page/buttons view)]
    (if (number? x)
      (let [current? (= page x)]
        ^{:key x}
        [button {:label    (str "Page " (inc x))
                 :current? current?
                 ;; The number after the current page is the button Next under another name.
                 :busy?    (and (= x (inc page)) (page/waiting? view))
                 :on-click (when-not current? #(go! table (constantly x)))}
         (inc x)])
      (let [n (if (= :back x) -5 5)]
        ^{:key x}
        [button {:label    (if (neg? n) "Back 5 pages" "Forward 5 pages")
                 :on-click #(go! table (fn [view] (page/jump view n)))}
         "…"]))))

(defn pagination
  "The page buttons: Previous, page numbers, and Next. The numbers are the first page, the three
   before the current one, the current one, and the next if there is one. For a table that knows its
   number of records they are the first page, five around the current one, and the last. A \"…\"
   stands for pages left out and jumps five. Renders nothing while there is only one page. The
   class names are Bootstrap 5's; no CSS comes with it.

     [dtable/pagination table]
     [dtable/pagination table {:class \"pagination-sm\"}]

   options:
     :prev-label, :next-label - default \"Previous\" and \"Next\"
     :class                   - added to the `ul`"
  ([table] (pagination table nil))
  ([table {:keys [prev-label next-label class]
           :or   {prev-label "Previous" next-label "Next"}}]
   (let [{:keys [page has-next? visible?] :as view} @(.-a-view ^Table (check-table table))
         waiting? (page/waiting? view)]
     (when visible?
       [:nav {:aria-label "Pagination"}
        [:ul.pagination {:class class}
         [button {:label     "Previous page"
                  :disabled? (zero? page)
                  :on-click  #(go! table page/previous)}
          prev-label]
         (numbers table view)
         ;; While waiting the button does nothing, but is not `disabled`, which would take the
         ;; keyboard focus from it on every click.
         [button {:label     "Next page"
                  :disabled? (not (or has-next? waiting?))
                  :busy?     waiting?
                  :on-click  #(go! table (comp inc :page))}
          next-label]]]))))
