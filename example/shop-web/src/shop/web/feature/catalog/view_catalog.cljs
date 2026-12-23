(ns shop.web.feature.catalog.view-catalog
  "What the shop sells: anyone signed in orders from here, an admin keeps the stock."
  (:require [bangmod.form.core :as form]
            [bangmod.http-api.core :as http-api]
            [bangmod.router.core :as router]
            [re-frame.core :as rf]
            [reagent.core :as r]
            [shop.web.api.response :as response]
            [shop.web.common.command :as command]
            [shop.web.common.number :as number]
            [shop.web.component.dialog :as dialog]
            [shop.web.component.form :as form-ui]
            [shop.web.component.live :as live]
            [shop.web.feature.catalog.logic :as logic]
            [shop.web.feature.orders.logic :as orders-logic]
            [shop.web.feature.orders.view :as orders-view]
            [shop.web.layout.core :as layout]
            [shop.web.validators :as v]))

(defn- show-dialog! [dialog]
  (rf/dispatch [:catalog/page-set :dialog dialog]))

(defn- close-dialog! []
  (show-dialog! nil))

(defn- close-unless-refused! [refusal]
  (when (nil? refusal) (close-dialog!))
  refusal)

(defn- show-order! [res]
  (if (:success? res)
    (do (router/navigate! (router/url-for :order-detail :id (:order-id (response/payload res))))
        nil)
    (command/outcome res orders-logic/reason->text)))

(defn- order-dialog [{:keys [stock-item-id name]}]
  (r/with-let [order-form (form/create-form :order-item {:initial-values {:qty "1"}})
               place! (form/create-form-submission order-form [_ values dispatch]
                        (let [placement (orders-logic/->placement
                                         (assoc values :stock-item-id stock-item-id))]
                          (dispatch (.then (command/request :orders :place {:params placement})
                                           show-order!))))]
    [dialog/dialog {:title (str "Order " name) :on-close close-dialog!}
     [:form {:on-submit place! :no-validate true}
      [orders-view/placement-fields order-form "order-item"]
      [form-ui/error order-form]
      [form-ui/submit-button order-form {:label "Place order" :busy-label "Placing…"}]]]))

(defn- restock-dialog [{:keys [stock-item-id name]}]
  (r/with-let [restock-form (form/create-form :restock-item)
               restock! (form/create-form-submission restock-form [_ {:keys [qty]} dispatch]
                          (dispatch (.then (command/submit :catalog :restock
                                                           {:params {:stock-item-id stock-item-id
                                                                     :qty (number/whole qty)}})
                                           close-unless-refused!)))]
    [dialog/dialog {:title (str "Restock " name) :on-close close-dialog!}
     [:form {:on-submit restock! :no-validate true}
      [form-ui/field restock-form :qty {:id "restock-qty" :label "Units to add"
                                        :input-mode "numeric"
                                        :validators [v/required (v/whole-between 1 1000000)]}]
      [form-ui/error restock-form]
      [form-ui/submit-button restock-form {:label "Add to stock" :busy-label "Adding…"}]]]))

(defn- create-dialog []
  (r/with-let [item-form (form/create-form :new-item {:initial-values {:currency "USD"}})
               create! (form/create-form-submission item-form [_ values dispatch]
                         (dispatch (.then (command/submit :catalog :create
                                                          {:params (logic/->stock-item values)})
                                          close-unless-refused!)))]
    [dialog/dialog {:title "New item" :on-close close-dialog!}
     [:form {:on-submit create! :no-validate true}
      [form-ui/field item-form :name {:id "new-item-name" :label "Name"
                                      :validators [v/required (v/length-between 1 200)]}]
      [form-ui/field item-form :sku {:id "new-item-sku" :label "SKU"
                                     :validators [v/required (v/length-between 1 50)]}]
      [form-ui/field item-form :price {:id "new-item-price" :label "Price" :input-mode "decimal"
                                       :validators [v/required v/price]}]
      [form-ui/field item-form :currency {:id "new-item-currency" :label "Currency"
                                          :validators [v/required v/currency]}]
      [form-ui/field item-form :initial-qty {:id "new-item-qty" :label "Units in stock"
                                             :input-mode "numeric"
                                             :validators [v/required (v/whole-between 0 1000000)]}]
      [form-ui/error item-form]
      [form-ui/submit-button item-form {:label "Create item" :busy-label "Creating…"}]]]))

(defn- item-card [{:keys [stock-item-id sku name price-cents currency available]} admin?]
  [:li.shop-card.shop-item
   [:h2 name]
   [:p.shop-muted sku]
   [:p.shop-price (number/money price-cents currency)]
   [:p (logic/availability available)]
   [:div.shop-item-actions
    [:button.btn.btn-primary {:type "button" :disabled (zero? available)
                              :aria-label (str "Order " name)
                              :on-click #(show-dialog! [:order stock-item-id])}
     "Order"]
    (when admin?
      [:button.btn.btn-outline-secondary {:type "button"
                                          :aria-label (str "Restock " name)
                                          :on-click #(show-dialog! [:restock stock-item-id])}
       "Restock"])]])

(defn- open-dialog [[kind stock-item-id] stock-items]
  (let [stock-item (first (filter #(= stock-item-id (:stock-item-id %)) stock-items))]
    (case kind
      :order [order-dialog stock-item]
      :restock [restock-dialog stock-item]
      :create [create-dialog])))

(defn- catalog []
  (r/with-let [changes (http-api/execute :catalog :changes)]
    (let [admin? @(rf/subscribe [:auth/admin?])
          {:keys [dialog]} @(rf/subscribe [:catalog/page])
          {:keys [stock-items]} (:data @changes)]
      [:<>
       [:header.shop-page-header
        [:h1 "Catalog"]
        (when admin?
          [:button.btn.btn-primary {:type "button" :on-click #(show-dialog! [:create])}
           "New item"])]
       [live/connection changes]
       (cond
         (nil? stock-items) [live/loading]
         (empty? stock-items) [:p.shop-empty "There is nothing for sale yet."]
         :else [:ul.shop-items
                (for [{:keys [stock-item-id] :as stock-item} stock-items]
                  ^{:key stock-item-id} [item-card stock-item admin?])])
       (when dialog
         [open-dialog dialog stock-items])])
    (finally (http-api/unsubscribe! changes)
             (rf/dispatch [:catalog/page-reset]))))

(def page (layout/app-page catalog))
