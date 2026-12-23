(ns shop.web.common.screen-test
  (:require [cljs.test :refer-macros [deftest is testing use-fixtures]]
            [re-frame.core :as rf]
            [shop.web.common.screen :as screen]))

(screen/register! :screen-test/page [:screen-test :page] {:tab :first :picked {}})

(def ^:private restore-re-frame! (atom nil))

(use-fixtures :each {:before #(reset! restore-re-frame! (rf/make-restore-fn))
                     :after #(@restore-re-frame!)})

(deftest the-first-write-keeps-the-other-initial-values
  (is (= {:tab :first :picked {}} @(rf/subscribe [:screen-test/page])))
  (rf/dispatch-sync [:screen-test/page-set [:picked "a"] true])
  (is (= {:tab :first :picked {"a" true}} @(rf/subscribe [:screen-test/page])))
  (testing "a key or a path reads a part of it"
    (is (= :first @(rf/subscribe [:screen-test/page :tab])))
    (is (= true @(rf/subscribe [:screen-test/page [:picked "a"]])))))

(deftest a-reset-brings-the-initial-values-back
  (rf/dispatch-sync [:screen-test/page-set :tab :second])
  (rf/dispatch-sync [:screen-test/page-reset])
  (is (= {:tab :first :picked {}} @(rf/subscribe [:screen-test/page]))))
