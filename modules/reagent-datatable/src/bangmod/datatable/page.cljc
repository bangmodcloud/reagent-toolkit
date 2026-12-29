(ns bangmod.datatable.page
  "What a table shows of its rows, and what its page buttons allow. Pages are 0-based. Kept
   free of reagent so it can be unit-tested under `:node-test`.

   A view is what a table derefs to, `:rows`, `:page`, `:page-size` and `:has-next?`, with
     :first-index - the position of the first of the rows in the whole list
     :loading?    - whether the rows are still those of an earlier page
     :visible?    - whether there is any other page to go to, so that buttons are needed")

(defn view
  "One page of `rows`, a vector of all there are. The page is clamped here, on every read, and
   the one in the pagination is left alone. So rows that shrink for a while, or are gone for a
   moment, do not lose the user's place."
  [rows {:keys [page page-size]}]
  (let [total     (count rows)
        page      (min page (quot (max 0 (dec total)) page-size))
        start     (* page page-size)
        end       (min total (+ start page-size))
        has-next? (< end total)]
    {:rows        (subvec rows start end)
     :page        page
     :page-size   page-size
     :has-next?   has-next?
     :first-index start
     :loading?    false
     :visible?    (or (pos? page) has-next?)}))

(defn server-view
  "`rows` as the server sent them, which is one page already. `wanted` is the pagination now and
   `shown` the one these rows were asked for with, nil when nothing has been answered.

   Nobody counts the rows, so a page that came back full is taken to have a next one. Whether
   the page being loaded has one is not known, so until it arrives there is none to go to."
  [rows {:keys [wanted shown loading?]}]
  (let [loading? (or (boolean loading?) (not= wanted shown))
        full?    (and (some? shown) (<= (:page-size shown) (count rows)))]
    {:rows        rows
     :page        (:page wanted)
     :page-size   (:page-size wanted)
     :has-next?   (and full? (not loading?))
     :first-index (* (:page shown 0) (:page-size shown 0))
     :loading?    loading?
     ;; The page shown counts too: buttons that went away while a page loads would take the
     ;; keyboard focus with them.
     :visible?    (or full? (pos? (:page wanted)) (pos? (:page shown 0)))}))

(defn resize
  "The pagination with a new page size, on the page that holds the first row of this one."
  [{:keys [page page-size]} new-size]
  {:page      (quot (* page page-size) new-size)
   :page-size new-size})
