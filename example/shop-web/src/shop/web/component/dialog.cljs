(ns shop.web.component.dialog)

(defn- open! [^js/HTMLDialogElement element]
  (when (and element (not (.-open element)))
    (.showModal element)))

(defn dialog
  "A modal dialog around `content`, open for as long as it is rendered. `on-close` runs when the
   person closes it, by button or by Escape, and has to stop rendering it."
  [{:keys [title on-close]} content]
  [:dialog.shop-dialog {:ref open! :on-close #(on-close) :aria-label title}
   [:header.shop-dialog-header
    [:h2 title]
    [:button.btn-close {:type "button" :aria-label "Close" :on-click #(on-close)}]]
   content])
