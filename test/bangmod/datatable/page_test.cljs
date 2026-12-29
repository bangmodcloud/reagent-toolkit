(ns bangmod.datatable.page-test
  (:require [bangmod.datatable.page :as page]
            [cljs.test :refer [deftest is testing]]))

(def ^:private rows (vec (range 25)))

(defn- at [page page-size] {:page page :page-size page-size})

(deftest view-test
  (testing "first, middle and last page"
    (is (= {:rows (vec (range 0 10)) :page 0 :page-size 10 :has-next? true
            :first-index 0 :loading? false :visible? true}
           (page/view rows (at 0 10))))
    (is (= {:rows (vec (range 10 20)) :page 1 :page-size 10 :has-next? true
            :first-index 10 :loading? false :visible? true}
           (page/view rows (at 1 10))))
    (is (= {:rows [20 21 22 23 24] :page 2 :page-size 10 :has-next? false
            :first-index 20 :loading? false :visible? true}
           (page/view rows (at 2 10)))))
  (testing "a page past the end shows the last one"
    (is (= (page/view rows (at 2 10)) (page/view rows (at 9 10)))))
  (testing "one page needs no buttons"
    (is (= {:rows rows :page 0 :page-size 100 :has-next? false
            :first-index 0 :loading? false :visible? false}
           (page/view rows (at 0 100)))))
  (testing "no rows"
    (is (= {:rows [] :page 0 :page-size 10 :has-next? false
            :first-index 0 :loading? false :visible? false}
           (page/view [] (at 2 10)))))
  (testing "a last page that is exactly full has no next one"
    (doseq [[total size] [[10 10] [20 10] [3 1] [25 25]]]
      (is (false? (:has-next? (page/view (vec (range total)) (at 99 size)))))
      (is (= (dec (quot total size)) (:page (page/view (vec (range total)) (at 99 size))))))))

(deftest every-row-is-on-one-page
  (doseq [total [0 1 9 10 11 25 100]
          size  [1 3 10 20]]
    (let [data  (vec (range total))
          pages (loop [pages [] n 0]
                  (let [view (page/view data (at n size))]
                    (if (:has-next? view) (recur (conj pages view) (inc n)) (conj pages view))))]
      (is (= data (into [] (mapcat :rows) pages)) (pr-str total size))
      (is (= (range (count pages)) (map :page pages)))
      (is (every? #(or (empty? (:rows %)) (= (:first-index %) (first (:rows %)))) pages)))))

(deftest resize-test
  (testing "the first visible row stays visible"
    (doseq [total [1 9 10 11 25 100]
            size  [1 3 10 20]
            new   [1 3 7 10 20 50]
            page  (range 0 12)]
      (let [data (vec (range total))
            view (page/view data (at page size))
            top  (first (:rows view))]
        (is (some #{top} (:rows (page/view data (page/resize (select-keys view [:page :page-size]) new))))
            (pr-str total size new page)))))
  (is (= {:page 2 :page-size 20} (page/resize (at 4 10) 20))))

(defn- server-view [n wanted shown loading?]
  (page/server-view (vec (range n)) {:wanted wanted :shown shown :loading? loading?}))

(deftest server-view-test
  (testing "the rows are shown as they came, and a full page is taken to have a next one"
    (is (= {:rows (vec (range 10)) :page 3 :page-size 10 :has-next? true
            :first-index 30 :loading? false :visible? true}
           (server-view 10 (at 3 10) (at 3 10) false)))
    (is (= 11 (count (:rows (server-view 11 (at 0 10) (at 0 10) false)))) "never cut")
    (is (true? (:has-next? (server-view 11 (at 0 10) (at 0 10) false)))))
  (testing "a page that is not full is the last"
    (is (false? (:has-next? (server-view 9 (at 3 10) (at 3 10) false))))
    (is (true? (:visible? (server-view 9 (at 3 10) (at 3 10) false))) "there is a previous one")
    (is (false? (:visible? (server-view 9 (at 0 10) (at 0 10) false)))))
  (testing "an empty page, which follows a last page that was exactly full"
    (is (= {:rows [] :page 4 :page-size 10 :has-next? false
            :first-index 40 :loading? false :visible? true}
           (server-view 0 (at 4 10) (at 4 10) false)))
    (is (false? (:visible? (server-view 0 (at 0 10) (at 0 10) false)))))
  (testing "before the first answer"
    (is (= {:rows [] :page 0 :page-size 10 :has-next? false
            :first-index 0 :loading? true :visible? false}
           (server-view 0 (at 0 10) nil true)))
    (is (true? (:visible? (server-view 0 (at 3 10) nil true))) "started on a later page")))

(deftest server-view-while-loading
  (testing "the page is the one being loaded, the rows and their index are of the one shown"
    (is (= {:rows (vec (range 10)) :page 4 :page-size 10 :has-next? false
            :first-index 30 :loading? true :visible? true}
           (server-view 10 (at 4 10) (at 3 10) true))))
  (testing "the buttons do not go away on the way to the first page"
    (is (true? (:visible? (server-view 3 (at 0 10) (at 1 10) true))))
    (is (true? (:visible? (server-view 10 (at 0 10) (at 0 10) true)))))
  (testing "a page that was asked for and not requested yet counts as loading"
    (is (true? (:loading? (server-view 10 (at 1 10) (at 0 10) false))))
    (is (false? (:has-next? (server-view 10 (at 1 10) (at 0 10) false))))
    (is (true? (:loading? (server-view 10 (at 0 20) (at 0 10) false)))))
  (testing "a page is full by the size it was asked for with"
    (is (true? (:visible? (server-view 10 (at 0 50) (at 0 10) true))))))

(def ^:private spare-keys [:first-index :loading? :visible?])

(deftest view-with-a-total
  (is (= {:rows [20 21 22 23 24] :page 2 :page-size 10 :has-next? false :total 25 :page-count 3}
         (apply dissoc (page/view rows (at 2 10) 25) spare-keys)))
  (testing "nothing else changes"
    (doseq [n [0 1 9 10 11 25] page [0 1 2 9] size [1 7 10 25]]
      (let [data (vec (range n))]
        (is (= (page/view data (at page size))
               (dissoc (page/view data (at page size) n) :total :page-count))
            (pr-str n page size)))))
  (testing "the pages are those of the rows, whatever the total says"
    (doseq [[n size pages] [[0 10 0] [1 10 1] [9 10 1] [10 10 1] [11 10 2] [20 10 2] [25 1 25]]
            total          [0 n 1000]]
      (let [view (page/view (vec (range n)) (at 99 size) total)]
        (is (= [total pages] [(:total view) (:page-count view)]) (pr-str n size))
        (is (= (:page view) (max 0 (dec pages))) "the last page there is a button for")))))

(defn- counted-view [n wanted shown loading? total]
  (page/server-view (vec (range n)) {:wanted wanted :shown shown :loading? loading? :total total}))

(deftest server-view-with-a-total
  (is (= {:rows (vec (range 10)) :page 3 :page-size 10 :has-next? true
          :first-index 30 :loading? false :visible? true :total 45 :page-count 5}
         (counted-view 10 (at 3 10) (at 3 10) false 45)))
  (testing "an exactly full last page has no next one"
    (is (false? (:has-next? (counted-view 10 (at 3 10) (at 3 10) false 40))))
    (is (false? (:visible? (counted-view 10 (at 0 10) (at 0 10) false 10)))))
  (testing "nor does the number of rows matter otherwise"
    (is (true? (:has-next? (counted-view 3 (at 0 10) (at 0 10) false 45)))))
  (testing "while a page loads the last known pages stay, and are the limit"
    (is (= [true 45 5] ((juxt :has-next? :total :page-count)
                        (counted-view 10 (at 3 10) (at 0 10) true 45))))
    (is (false? (:has-next? (counted-view 10 (at 4 10) (at 0 10) true 45))))
    (is (= 3 (:page-count (counted-view 10 (at 0 20) (at 0 10) true 45))) "of the new size"))
  (testing "past the end"
    (is (= [false true 3] ((juxt :has-next? :visible? :page-count)
                           (counted-view 0 (at 4 10) (at 4 10) false 25))))
    (is (= [false true 0] ((juxt :has-next? :visible? :page-count)
                           (counted-view 0 (at 4 10) (at 4 10) false 0)))))
  (testing "no records, no buttons"
    (is (= [false 0 0] ((juxt :visible? :total :page-count)
                        (counted-view 0 (at 0 10) (at 0 10) false 0)))))
  (testing "an unknown total leaves everything as it is without one"
    (is (not-any? #(contains? (counted-view 10 (at 1 10) (at 1 10) false nil) %)
                  [:total :page-count]))))

(deftest previous-test
  (is (= 2 (page/previous {:page 3})))
  (is (= 0 (page/previous {:page 0})))
  (is (= 2 (page/previous {:page 3 :page-count 5})))
  (testing "from past the end to the last page that exists"
    (is (= 2 (page/previous {:page 9 :page-count 3})))
    (is (= 2 (page/previous {:page 3 :page-count 3})))
    (is (= 0 (page/previous {:page 9 :page-count 0})))))

(defn- buttons [page page-count]
  (page/buttons {:page page :page-count page-count}))

(deftest buttons-test
  (is (= [0 1 2 3 4 :forward 19] (buttons 0 20)))
  (is (= [0 1 2 3 4 5 :forward 19] (buttons 3 20)))
  (is (= [0 1 2 3 4 5 6 :forward 19] (buttons 4 20)) "a gap of one page shows it")
  (is (= [0 :back 3 4 5 6 7 :forward 19] (buttons 5 20)))
  (is (= [0 :back 12 13 14 15 16 :forward 19] (buttons 14 20)))
  (is (= [0 :back 13 14 15 16 17 18 19] (buttons 15 20)) "a gap of one page shows it")
  (is (= [0 :back 15 16 17 18 19] (buttons 19 20)))
  (is (= [0 1 2] (buttons 1 3)))
  (testing "past the end, and without rows"
    (is (= [0 1 2] (buttons 9 3)))
    (is (= [0] (buttons 9 1)))
    (is (= [0] (buttons 9 0)))))

(deftest buttons-for-any-page
  (doseq [page-count (range 1 30)
          page       (range page-count)]
    (let [shown (buttons page page-count)
          pages (filter number? shown)
          about (pr-str page page-count shown)]
      (is (= [0 (dec page-count)] [(first pages) (last pages)]) about)
      (is (some #{page} pages) about)
      (is (apply < -1 pages) about)
      (is (<= (min 5 page-count) (count pages) 9) about)
      (doseq [[a b c] (partition 3 1 shown)
              :when (keyword? b)]
        (is (< 2 (- c a)) (str "stands for two pages or more " about)))
      (doseq [[a b] (partition 2 1 shown)
              :when (and (number? a) (number? b))]
        (is (= 1 (- b a)) about))
      (testing "a jump goes the whole five pages wherever there is a button for it"
        (when (some #{:back} shown)
          (is (= (- page 5) (page/jump {:page page :page-count page-count} -5)) about))
        (when (some #{:forward} shown)
          (is (= (+ page 5) (page/jump {:page page :page-count page-count} 5)) about))))))

(deftest jump-stays-on-pages-that-exist
  (is (= 0 (page/jump {:page 3 :page-count 20} -5)))
  (is (= 19 (page/jump {:page 17 :page-count 20} 5)))
  (is (= 14 (page/jump {:page 99 :page-count 20} -5)) "from past the end")
  (is (= 0 (page/jump {:page 9 :page-count 0} 5))))

(defn- uncounted [page has-next? loading?]
  (page/buttons {:page page :has-next? has-next? :loading? loading?}))

(deftest buttons-without-a-total
  (testing "with a next page"
    (is (= [0 1] (uncounted 0 true false)))
    (is (= [0 1 2 3 4] (uncounted 3 true false)))
    (is (= [0 1 2 3 4 5] (uncounted 4 true false)))
    (is (= [0 1 2 3 4 5 6] (uncounted 5 true false)) "a gap of one page shows it")
    (is (= [0 :back 3 4 5 6 7] (uncounted 6 true false)))
    (is (= [0 :back 6 7 8 9 10] (uncounted 9 true false))))
  (testing "while it is not known whether there is one"
    (is (= (uncounted 9 true false) (uncounted 9 false true))))
  (testing "the last page"
    (is (= [0 :back 6 7 8 9] (uncounted 9 false false)))
    (is (= [0] (uncounted 0 false false)))))

(deftest buttons-without-a-total-for-any-page
  (doseq [page               (range 30)
          [has-next? loading?] [[true false] [false false] [false true]]]
    (let [shown (uncounted page has-next? loading?)
          pages (filter number? shown)
          next? (or has-next? loading?)
          about (pr-str page has-next? loading? shown)]
      (is (= 0 (first pages)) about)
      (is (= (if next? (inc page) page) (last pages)) (str "nothing after the next page " about))
      (is (every? (set pages) (range (max 0 (- page 3)) (inc page))) about)
      (is (not-any? #{:forward} shown) about)
      (is (= (< 5 page) (boolean (some #{:back} shown))) about)
      (is (apply < -1 pages) about)
      (is (<= (count pages) 7) about)
      (doseq [[a b] (partition 2 1 shown)
              :when (and (number? a) (number? b))]
        (is (= 1 (- b a)) about))
      (when (some #{:back} shown)
        (is (< 2 (- (nth shown 2) 0)) (str "stands for two pages or more " about))
        (is (= (- page 5) (page/jump {:page page :has-next? has-next? :loading? loading?} -5)))))))

(deftest a-page-that-is-not-known-is-not-loaded
  (testing "without a total: up to the current page, and the next if there is one"
    (is (= [true true true true false] (map #(page/reachable? {:page 2 :has-next? true} %) (range 5))))
    (is (= [true true true false false] (map #(page/reachable? {:page 2 :has-next? false} %) (range 5))))
    (is (not (page/reachable? {:page 2 :has-next? false :loading? true} 3)) "not while waiting"))
  (testing "with a total: up to the last page, from wherever"
    (is (= [true true true false] (map #(page/reachable? {:page 0 :page-count 3 :has-next? true} %) (range 4))))
    (is (= [true true true false] (map #(page/reachable? {:page 9 :page-count 3 :has-next? false} %) (range 4))))
    (is (page/reachable? {:page 9 :page-count 0 :has-next? false} 0) "the first page always does")))
