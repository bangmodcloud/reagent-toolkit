(ns bangmod.datatable.page
  "What a table shows of its rows, and what its page buttons allow. Pages are counted from 1,
   the positions of rows from 0. Kept free of reagent so it can be unit-tested under
   `:node-test`.

   A view is what a table derefs to, `:rows`, `:page`, `:page-size` and `:has-next?`, with
     :first-index - the position of the first of the rows in the whole list
     :loading?    - whether the rows are still those of an earlier page
     :visible?    - whether there is any other page to go to, so that buttons are needed
   and, only while the number of records is known,
     :total       - that number
     :page-count  - how many pages there are, 0 without any rows"
  (:require [bangmod.datatable.check :refer [check]]))

(defn check-size [x]
  (check (and (integer? x) (pos? x)) "a page size that is a positive integer" x))

(defn start
  "The pagination to start with, from the options of `create-pagination`."
  [{:keys [page page-size]}]
  {:page      (let [page (if (nil? page) 1 page)]
                (check (and (integer? page) (pos? page))
                       "a page that is a positive integer (pages are counted from 1)" page))
   :page-size (check-size (if (nil? page-size) 10 page-size))})

(defn- count-pages [n page-size]
  (quot (+ n (dec page-size)) page-size))

(defn- first-index
  "The position in the whole list of the first row of a page."
  [{:keys [page page-size]}]
  (* (dec page) page-size))

(defn view
  "One page of `rows`, a vector of all there are. The page is clamped here, on every read, and
   the one in the pagination is left alone. So rows that shrink for a while, or are gone for a
   moment, do not lose the user's place.

   `total` is the number of records, nil when it is not known. It may be more than there are
   rows, as when they are filtered, so the pages are counted from the rows."
  ([rows pagination] (view rows pagination nil))
  ([rows {:keys [page page-size]} total]
   (let [row-count (count rows)
         page      (min page (max 1 (count-pages row-count page-size)))
         start     (first-index {:page page :page-size page-size})
         end       (min row-count (+ start page-size))
         has-next? (< end row-count)]
     (cond-> {:rows        (subvec rows start end)
              :page        page
              :page-size   page-size
              :has-next?   has-next?
              :first-index start
              :loading?    false
              :visible?    (or (< 1 page) has-next?)}
       (some? total) (assoc :total total :page-count (count-pages row-count page-size))))))

(defn server-view
  "`rows` as the server sent them, which is one page already. `wanted` is the pagination now and
   `shown` the one these rows were asked for with, nil when nothing has been answered. `total`
   is the number of records that came with these rows, nil when it is not known.

   Without a total, a page that came back full is taken to have a next one. Whether the page
   being loaded has one is not known, so until it arrives there is none to go to. With a total
   there is no need to wait: the pages are the ones last known."
  [rows {:keys [wanted shown loading? total]}]
  (let [loading?   (or (boolean loading?) (not= wanted shown))
        full?      (and (some? shown) (<= (:page-size shown) (count rows)))
        page-count (when (some? total) (count-pages total (:page-size wanted)))]
    (cond-> {:rows        rows
             :page        (:page wanted)
             :page-size   (:page-size wanted)
             :has-next?   (if page-count
                            (< (:page wanted) page-count)
                            (and full? (not loading?)))
             :first-index (if shown (first-index shown) 0)
             :loading?    loading?
             ;; The page shown counts too: buttons that went away while a page loads would take
             ;; the keyboard focus with them.
             :visible?    (or (if page-count (< 1 page-count) full?)
                              (< 1 (:page wanted))
                              (< 1 (:page shown 1)))}
      page-count (assoc :total total :page-count page-count))))

(defn- last-known
  "The last page, or without a number of pages the one in `view`, as nobody knows of a later one."
  [{:keys [page page-count]}]
  (if page-count (max 1 page-count) page))

(defn reachable?
  "Whether there is a page `n` to go to. The one after the current page is, if there is a next one."
  [{:keys [page has-next?] :as view} n]
  (or (<= n (last-known view))
      (and has-next? (= n (inc page)))))

(defn previous
  "The page that the button Previous goes to. From a page past the end it is the last one, if
   the number of pages is known."
  [view]
  (max 1 (min (dec (:page view)) (last-known view))))

(defn waiting?
  "Whether it will only be known when the page has loaded if there is a next one."
  [{:keys [loading? page-count]}]
  (and loading? (nil? page-count)))

(defn jump
  "The page `n` pages on from the one in `view`, or the last known or the first one."
  [view n]
  (let [end (last-known view)]
    (-> (min (:page view) end) (+ n) (min end) (max 1))))

(defn buttons
  "The pages to show a button for. With a number of pages they are five around the one in `view`,
   the first and the last. Without one they are the first, three before the one in `view`, that
   one, and the next if there is one or may be: nothing says which page is the last. `:back` and
   `:forward` stand for two or more pages that are left out. A single one is shown."
  [{:keys [page page-count has-next?] :as view}]
  (let [end  (cond-> (last-known view)
               (and (nil? page-count) (or has-next? (waiting? view))) inc)
        from (max 1 (if page-count (min (- page 2) (- end 4)) (- page 3)))
        to   (if page-count (min end (+ from 4)) end)]
    (vec (concat (if (< 3 from) [1 :back] (range 1 from))
                 (range from (inc to))
                 (if (< 2 (- end to)) [:forward end] (range (inc to) (inc end)))))))

(defn resize
  "The pagination with a new page size, on the page that holds the first row of this one."
  [pagination new-size]
  {:page      (inc (quot (first-index pagination) new-size))
   :page-size new-size})
