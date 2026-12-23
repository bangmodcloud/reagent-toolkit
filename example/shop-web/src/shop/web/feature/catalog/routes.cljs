(ns shop.web.feature.catalog.routes
  (:require [shop.web.feature.catalog.view-catalog :as catalog]))

(def routes
  ["" {"/" [:catalog catalog/page]}])
