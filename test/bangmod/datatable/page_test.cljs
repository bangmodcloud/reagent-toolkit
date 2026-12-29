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
