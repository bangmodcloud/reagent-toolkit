(ns bangmod.datatable.calls-test
  (:require [bangmod.datatable.calls :as calls]
            [cljs.test :refer [deftest is testing]]))

(defn- at [page] {:page page :page-size 10})
(defn- args [filter page] [:users {:q filter :page page}])

(defn- log-of
  "The log after a call for `filter` on `page`."
  [filter page]
  (calls/sent (args filter page) (at page)))

(deftest the-first-call-is-due-and-not-a-filter-change
  (is (calls/due? nil))
  (is (nil? (calls/look nil (args "a" 3) (at 3))))
  (is (not (calls/due? (log-of "a" 3))))
  (is (not (:filtered? (log-of "a" 3)))))

(deftest a-page-change-is-due
  (let [log (-> (log-of "a" 0)
                (calls/look (args "a" 0) (at 0))
                (calls/look (args "a" 1) (at 1)))]
    (is (calls/due? log))
    (is (not (:filtered? log)))))

(deftest any-other-change-is-a-filter-change
  (let [log (calls/look (log-of "a" 3) (args "b" 3) (at 3))]
    (is (calls/due? log))
    (is (:filtered? log)))
  (testing "and stays one through the page changes that follow it"
    (let [log (-> (log-of "a" 3)
                  (calls/look (args "b" 3) (at 3))
                  (calls/look (args "b" 4) (at 4)))]
      (is (calls/due? log))
      (is (:filtered? log))))
  (testing "also when it follows a page change"
    (let [log (-> (log-of "a" 3)
                  (calls/look (args "a" 3) (at 3))
                  (calls/look (args "a" 4) (at 4))
                  (calls/look (args "b" 4) (at 4)))]
      (is (:filtered? log)))))

(deftest what-went-back-is-not-due
  (testing "equal arguments, however new"
    (is (not (calls/due? (calls/look (log-of "a" 3) (args "a" 3) (at 3))))))
  (testing "a filter, and no filter change is left behind for the next page change"
    (let [log (-> (log-of "a" 3)
                  (calls/look (args "b" 3) (at 3))
                  (calls/look (args "a" 3) (at 3)))]
      (is (not (calls/due? log)))
      (is (not (:filtered? log)))
      (is (not (:filtered? (calls/look log (args "a" 4) (at 4)))))))
  (testing "a page"
    (is (not (calls/due? (-> (log-of "a" 3)
                             (calls/look (args "a" 4) (at 4))
                             (calls/look (args "a" 3) (at 3))))))))

(deftest looking-after-a-while
  (testing "a filter changed while nothing showed the table"
    (is (:filtered? (calls/look (log-of "a" 3) (args "b" 3) (at 3)))))
  (testing "the page did, so it was asked for and is kept"
    (is (not (:filtered? (calls/look (log-of "a" 3) (args "a" 5) (at 5)))))))
