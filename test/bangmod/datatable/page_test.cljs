(ns bangmod.datatable.page-test
  (:require [bangmod.datatable.page :as page]
            [cljs.test :refer [deftest is testing]]))

(def ^:private rows (vec (range 25)))

(defn- at [page page-size] {:page page :page-size page-size})

(deftest start-test
  (testing "the defaults, also for nil"
    (is (= {:page 1 :page-size 10} (page/start {})))
    (is (= {:page 1 :page-size 10} (page/start nil)))
    (is (= {:page 1 :page-size 25} (page/start {:page nil :page-size 25}))))
  (is (= {:page 3 :page-size 10} (page/start {:page 3 :page-size nil})))
  (testing "a page is counted from 1, and the error says so"
    (doseq [[page shown] [[0 "0"] [-1 "-1"] ["1" "\"1\""] [1.5 "1.5"] [:first ":first"]]]
      (is (= (str "datatable: expected a page that is a positive integer (pages are counted from 1),"
                  " got " shown)
             (try (page/start {:page page}) nil
                  (catch :default e (ex-message e)))))))
  (testing "a size"
    (doseq [size [0 -1 "10" 2.5]]
      (is (thrown-with-msg? ExceptionInfo #"a page size that is a positive integer, got"
                            (page/start {:page-size size}))
          (pr-str size)))))

(deftest view-test
  (testing "first, middle and last page"
    (is (= {:rows (vec (range 0 10)) :page 1 :page-size 10 :has-next? true
            :first-index 0 :loading? false :visible? true}
           (page/view rows (at 1 10))))
    (is (= {:rows (vec (range 10 20)) :page 2 :page-size 10 :has-next? true
            :first-index 10 :loading? false :visible? true}
           (page/view rows (at 2 10))))
    (is (= {:rows [20 21 22 23 24] :page 3 :page-size 10 :has-next? false
            :first-index 20 :loading? false :visible? true}
           (page/view rows (at 3 10)))))
  (testing "a page past the end shows the last one"
    (is (= (page/view rows (at 3 10)) (page/view rows (at 10 10)))))
  (testing "one page needs no buttons"
    (is (= {:rows rows :page 1 :page-size 100 :has-next? false
            :first-index 0 :loading? false :visible? false}
           (page/view rows (at 1 100)))))
  (testing "no rows"
    (is (= {:rows [] :page 1 :page-size 10 :has-next? false
            :first-index 0 :loading? false :visible? false}
           (page/view [] (at 3 10)))))
  (testing "no rows are on page 1, whichever page was asked for"
    (is (= [1 1 1] (map #(:page (page/view [] (at % 10))) [1 2 10])))
    (is (= [1 0] ((juxt :page :page-count) (page/view [] (at 3 10) 0)))))
  (testing "a last page that is exactly full has no next one"
    (doseq [[total size] [[10 10] [20 10] [3 1] [25 25]]]
      (is (false? (:has-next? (page/view (vec (range total)) (at 100 size)))))
      (is (= (quot total size) (:page (page/view (vec (range total)) (at 100 size))))))))

(deftest every-row-is-on-one-page
  (doseq [total [0 1 9 10 11 25 100]
          size  [1 3 10 20]]
    (let [data  (vec (range total))
          pages (loop [pages [] n 1]
                  (let [view (page/view data (at n size))]
                    (if (:has-next? view) (recur (conj pages view) (inc n)) (conj pages view))))]
      (is (= data (into [] (mapcat :rows) pages)) (pr-str total size))
      (is (= (range 1 (inc (count pages))) (map :page pages)))
      (is (every? #(or (empty? (:rows %)) (= (:first-index %) (first (:rows %)))) pages)))))

(deftest resize-test
  (testing "the first visible row stays visible"
    (doseq [total [1 9 10 11 25 100]
            size  [1 3 10 20]
            new   [1 3 7 10 20 50]
            page  (range 1 13)]
      (let [data (vec (range total))
            view (page/view data (at page size))
            top  (first (:rows view))]
        (is (some #{top} (:rows (page/view data (page/resize (select-keys view [:page :page-size]) new))))
            (pr-str total size new page)))))
  (is (= {:page 3 :page-size 20} (page/resize (at 5 10) 20)))
  (testing "from the first, a middle and the last of 25 rows"
    (doseq [[page new to] [[1 20 1] [1 3 1] [2 20 1] [2 5 3] [2 10 2] [3 20 2] [3 3 7] [3 50 1]]]
      (is (= {:page to :page-size new} (page/resize (at page 10) new)) (pr-str page new)))))

(defn- server-view [n wanted shown loading?]
  (page/server-view (vec (range n)) {:wanted wanted :shown shown :loading? loading?}))

(deftest server-view-test
  (testing "the rows are shown as they came, and a full page is taken to have a next one"
    (is (= {:rows (vec (range 10)) :page 4 :page-size 10 :has-next? true
            :first-index 30 :loading? false :visible? true}
           (server-view 10 (at 4 10) (at 4 10) false)))
    (is (= 11 (count (:rows (server-view 11 (at 1 10) (at 1 10) false)))) "never cut")
    (is (true? (:has-next? (server-view 11 (at 1 10) (at 1 10) false)))))
  (testing "a page that is not full is the last"
    (is (false? (:has-next? (server-view 9 (at 4 10) (at 4 10) false))))
    (is (true? (:visible? (server-view 9 (at 4 10) (at 4 10) false))) "there is a previous one")
    (is (false? (:visible? (server-view 9 (at 1 10) (at 1 10) false)))))
  (testing "an empty page, which follows a last page that was exactly full"
    (is (= {:rows [] :page 5 :page-size 10 :has-next? false
            :first-index 40 :loading? false :visible? true}
           (server-view 0 (at 5 10) (at 5 10) false)))
    (is (false? (:visible? (server-view 0 (at 1 10) (at 1 10) false)))))
  (testing "before the first answer"
    (is (= {:rows [] :page 1 :page-size 10 :has-next? false
            :first-index 0 :loading? true :visible? false}
           (server-view 0 (at 1 10) nil true)))
    (is (true? (:visible? (server-view 0 (at 4 10) nil true))) "started on a later page")))

(deftest server-view-while-loading
  (testing "the page is the one being loaded, the rows and their index are of the one shown"
    (is (= {:rows (vec (range 10)) :page 5 :page-size 10 :has-next? false
            :first-index 30 :loading? true :visible? true}
           (server-view 10 (at 5 10) (at 4 10) true))))
  (testing "the buttons do not go away on the way to the first page"
    (is (true? (:visible? (server-view 3 (at 1 10) (at 2 10) true))))
    (is (true? (:visible? (server-view 10 (at 1 10) (at 1 10) true)))))
  (testing "a page that was asked for and not requested yet counts as loading"
    (is (true? (:loading? (server-view 10 (at 2 10) (at 1 10) false))))
    (is (false? (:has-next? (server-view 10 (at 2 10) (at 1 10) false))))
    (is (true? (:loading? (server-view 10 (at 1 20) (at 1 10) false)))))
  (testing "a page is full by the size it was asked for with"
    (is (true? (:visible? (server-view 10 (at 1 50) (at 1 10) true))))))

(def ^:private spare-keys [:first-index :loading? :visible?])

(deftest view-with-a-total
  (is (= {:rows [20 21 22 23 24] :page 3 :page-size 10 :has-next? false :total 25 :page-count 3}
         (apply dissoc (page/view rows (at 3 10) 25) spare-keys)))
  (testing "nothing else changes"
    (doseq [n [0 1 9 10 11 25] page [1 2 3 10] size [1 7 10 25]]
      (let [data (vec (range n))]
        (is (= (page/view data (at page size))
               (dissoc (page/view data (at page size) n) :total :page-count))
            (pr-str n page size)))))
  (testing "the pages are those of the rows, whatever the total says"
    (doseq [[n size pages] [[0 10 0] [1 10 1] [9 10 1] [10 10 1] [11 10 2] [20 10 2] [25 1 25]]
            total          [0 n 1000]]
      (let [view (page/view (vec (range n)) (at 100 size) total)]
        (is (= [total pages] [(:total view) (:page-count view)]) (pr-str n size))
        (is (= (:page view) (max 1 pages)) "the last page there is a button for")))))

(defn- counted-view [n wanted shown loading? total]
  (page/server-view (vec (range n)) {:wanted wanted :shown shown :loading? loading? :total total}))

(deftest server-view-with-a-total
  (is (= {:rows (vec (range 10)) :page 4 :page-size 10 :has-next? true
          :first-index 30 :loading? false :visible? true :total 45 :page-count 5}
         (counted-view 10 (at 4 10) (at 4 10) false 45)))
  (testing "an exactly full last page has no next one"
    (is (false? (:has-next? (counted-view 10 (at 4 10) (at 4 10) false 40))))
    (is (false? (:visible? (counted-view 10 (at 1 10) (at 1 10) false 10)))))
  (testing "nor does the number of rows matter otherwise"
    (is (true? (:has-next? (counted-view 3 (at 1 10) (at 1 10) false 45)))))
  (testing "while a page loads the last known pages stay, and are the limit"
    (is (= [true 45 5] ((juxt :has-next? :total :page-count)
                        (counted-view 10 (at 4 10) (at 1 10) true 45))))
    (is (false? (:has-next? (counted-view 10 (at 5 10) (at 1 10) true 45))))
    (is (= 3 (:page-count (counted-view 10 (at 1 20) (at 1 10) true 45))) "of the new size"))
  (testing "past the end"
    (is (= [false true 3] ((juxt :has-next? :visible? :page-count)
                           (counted-view 0 (at 5 10) (at 5 10) false 25))))
    (is (= [false true 0] ((juxt :has-next? :visible? :page-count)
                           (counted-view 0 (at 5 10) (at 5 10) false 0)))))
  (testing "no records, no buttons"
    (is (= [false 0 0] ((juxt :visible? :total :page-count)
                        (counted-view 0 (at 1 10) (at 1 10) false 0)))))
  (testing "an unknown total leaves everything as it is without one"
    (is (not-any? #(contains? (counted-view 10 (at 2 10) (at 2 10) false nil) %)
                  [:total :page-count]))))

(deftest previous-test
  (is (= 3 (page/previous {:page 4})))
  (is (= 1 (page/previous {:page 1})))
  (is (= 3 (page/previous {:page 4 :page-count 5})))
  (testing "from past the end to the last page that exists"
    (is (= 3 (page/previous {:page 10 :page-count 3})))
    (is (= 3 (page/previous {:page 4 :page-count 3})))
    (is (= 1 (page/previous {:page 10 :page-count 0})))))

(defn- buttons [page page-count]
  (page/buttons {:page page :page-count page-count}))

(deftest buttons-test
  (is (= [1 2 3 4 5 :forward 20] (buttons 1 20)))
  (is (= [1 2 3 4 5 6 :forward 20] (buttons 4 20)))
  (is (= [1 2 3 4 5 6 7 :forward 20] (buttons 5 20)) "a gap of one page shows it")
  (is (= [1 :back 4 5 6 7 8 :forward 20] (buttons 6 20)))
  (is (= [1 :back 13 14 15 16 17 :forward 20] (buttons 15 20)))
  (is (= [1 :back 14 15 16 17 18 19 20] (buttons 16 20)) "a gap of one page shows it")
  (is (= [1 :back 16 17 18 19 20] (buttons 20 20)))
  (is (= [1 2 3] (buttons 2 3)))
  (testing "past the end, and without rows"
    (is (= [1 2 3] (buttons 10 3)))
    (is (= [1] (buttons 10 1)))
    (is (= [1] (buttons 10 0)))))

(deftest buttons-for-any-page
  (doseq [page-count (range 1 30)
          page       (range 1 (inc page-count))]
    (let [shown (buttons page page-count)
          pages (filter number? shown)
          about (pr-str page page-count shown)]
      (is (= [1 page-count] [(first pages) (last pages)]) about)
      (is (some #{page} pages) about)
      (is (apply < 0 pages) about)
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
  (is (= 1 (page/jump {:page 4 :page-count 20} -5)))
  (is (= 20 (page/jump {:page 18 :page-count 20} 5)))
  (is (= 15 (page/jump {:page 100 :page-count 20} -5)) "from past the end")
  (is (= 1 (page/jump {:page 10 :page-count 0} 5))))

(defn- uncounted [page has-next? loading?]
  (page/buttons {:page page :has-next? has-next? :loading? loading?}))

(deftest buttons-without-a-total
  (testing "with a next page"
    (is (= [1 2] (uncounted 1 true false)))
    (is (= [1 2 3 4 5] (uncounted 4 true false)))
    (is (= [1 2 3 4 5 6] (uncounted 5 true false)))
    (is (= [1 2 3 4 5 6 7] (uncounted 6 true false)) "a gap of one page shows it")
    (is (= [1 :back 4 5 6 7 8] (uncounted 7 true false)))
    (is (= [1 :back 7 8 9 10 11] (uncounted 10 true false))))
  (testing "while it is not known whether there is one"
    (is (= (uncounted 10 true false) (uncounted 10 false true))))
  (testing "the last page"
    (is (= [1 :back 7 8 9 10] (uncounted 10 false false)))
    (is (= [1] (uncounted 1 false false)))))

(deftest buttons-without-a-total-for-any-page
  (doseq [page               (range 1 31)
          [has-next? loading?] [[true false] [false false] [false true]]]
    (let [shown (uncounted page has-next? loading?)
          pages (filter number? shown)
          next? (or has-next? loading?)
          about (pr-str page has-next? loading? shown)]
      (is (= 1 (first pages)) about)
      (is (= (if next? (inc page) page) (last pages)) (str "nothing after the next page " about))
      (is (every? (set pages) (range (max 1 (- page 3)) (inc page))) about)
      (is (not-any? #{:forward} shown) about)
      (is (= (< 6 page) (boolean (some #{:back} shown))) about)
      (is (apply < 0 pages) about)
      (is (<= (count pages) 7) about)
      (doseq [[a b] (partition 2 1 shown)
              :when (and (number? a) (number? b))]
        (is (= 1 (- b a)) about))
      (when (some #{:back} shown)
        (is (< 2 (- (nth shown 2) 1)) (str "stands for two pages or more " about))
        (is (= (- page 5) (page/jump {:page page :has-next? has-next? :loading? loading?} -5)))))))

(deftest a-page-that-is-not-known-is-not-loaded
  (testing "without a total: up to the current page, and the next if there is one"
    (is (= [true true true true false] (map #(page/reachable? {:page 3 :has-next? true} %) (range 1 6))))
    (is (= [true true true false false] (map #(page/reachable? {:page 3 :has-next? false} %) (range 1 6))))
    (is (not (page/reachable? {:page 3 :has-next? false :loading? true} 4)) "not while waiting"))
  (testing "with a total: up to the last page, from wherever"
    (is (= [true true true false] (map #(page/reachable? {:page 1 :page-count 3 :has-next? true} %) (range 1 5))))
    (is (= [true true true false] (map #(page/reachable? {:page 10 :page-count 3 :has-next? false} %) (range 1 5))))
    (is (page/reachable? {:page 10 :page-count 0 :has-next? false} 1) "the first page always does")))
