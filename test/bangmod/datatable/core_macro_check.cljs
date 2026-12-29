(ns bangmod.datatable.core-macro-check
  "Not a test — a namespace the :lib-check build compiles to prove `dtable/table-rows` and
   `dtable/serverside-data` are reachable through `[bangmod.datatable.core :as dtable]` alone
   (core.cljs self-requires its macros) and that their forms compile. What they do at run time
   is tested in `bangmod.datatable.rows-test`, `page-test` and `calls-test`."
  (:require [bangmod.datatable.core :as dtable]
            [reagent.core :as r]))

(defn user-table [table]
  [:<>
   [:table
    [:tbody
     (dtable/table-rows table [user]
       [:tr [:td (:name user)]])]
    [:tbody
     (dtable/table-rows table [{:keys [name] :as user} index]
       [:tr [:td (inc index)] [:td name] [:td (:age user)]])]]
   [dtable/pagination table]])

(defn server-table [load-users]
  (r/with-let [pagination (dtable/create-pagination {:page 0 :page-size 10})
               users      (dtable/serverside-data (load-users :all {:params @pagination}))
               table      (dtable/create {:data        users
                                          :row-fetcher #(:data %)
                                          :pagination  pagination})]
    [user-table table]))
