(ns shop.web.layout.core
  "What surrounds every screen of a signed-in person."
  (:require [bangmod.form.core :as form]
            [bangmod.router.core :as router]
            [re-frame.core :as rf]
            [reagent.core :as r]
            [shop.web.common.command :as command]
            [shop.web.common.screen :as screen]
            [shop.web.component.flash :as flash]
            [shop.web.component.form :as form-ui]
            [shop.web.feature.authentication.event :as auth]))

(screen/register! :layout/shell [:layout] {:sidebar-open? false})

(defn- show-sidebar! [open?]
  (rf/dispatch [:layout/shell-set :sidebar-open? open?]))

(defn- sidebar-link [route label]
  (let [current? (= route @router/atom-matched-route)]
    [:a.shop-sidebar-link {:href (router/url-for route)
                           :class (when current? "active")
                           :aria-current (when current? "page")
                           :on-click #(show-sidebar! false)}
     label]))

(defn- sign-out []
  (r/with-let [logout (form/create-form :logout)
               logout! (form/create-form-submission logout [_ _ dispatch]
                         (dispatch (.then (command/request :bff :logout)
                                          (fn [res]
                                            (when (:success? res) (auth/after-logout!))
                                            (command/outcome res)))))]
    [form-ui/action logout logout! {:label "Sign out" :busy-label "Signing out…"
                                    :kind "btn-outline-light btn-sm"}]))

(defn- shell [content]
  (let [{:keys [sidebar-open?]} @(rf/subscribe [:layout/shell])
        admin? @(rf/subscribe [:auth/admin?])]
    [:div.shop-shell
     [:aside.shop-sidebar {:class (when sidebar-open? "open")}
      [:p.shop-brand "Shop"]
      [:nav.shop-sidebar-nav {:aria-label "Main"}
       [sidebar-link :catalog "Catalog"]
       [sidebar-link :orders "My orders"]
       (when admin?
         [sidebar-link :admin-orders "All orders"])]
      [:div.shop-sidebar-user
       [:span (:email @(rf/subscribe [:auth/user]))]
       (when admin?
         [:span.badge.text-bg-light "Admin"])
       [sign-out]]]
     (when sidebar-open?
       [:div.shop-sidebar-backdrop {:on-click #(show-sidebar! false)}])
     [:div.shop-main
      [:button.btn.btn-outline-secondary.shop-menu-button
       {:type "button" :aria-expanded sidebar-open? :on-click #(show-sidebar! true)}
       "Menu"]
      [flash/toast]
      [:main [content]]]]))

(defn app-page
  "`content`, a component without arguments, inside the shell → the `page` of a route."
  [content]
  (fn [] [shell content]))
