(ns shop.web.feature.catalog.event
  "`:catalog/page` — the open dialog: `[:order stock-item-id]`, `[:restock stock-item-id]`,
   `[:create]`, or nil."
  (:require [shop.web.common.screen :as screen]))

(screen/register! :catalog/page [:catalog :page] {:dialog nil})
