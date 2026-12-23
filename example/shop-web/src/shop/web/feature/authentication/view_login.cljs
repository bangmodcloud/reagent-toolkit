(ns shop.web.feature.authentication.view-login
  "The front door: sign in, or create an account."
  (:require [bangmod.form.core :as form]
            [clojure.string :as str]
            [re-frame.core :as rf]
            [reagent.core :as r]
            [shop.web.common.command :as command]
            [shop.web.component.form :as form-ui]
            [shop.web.feature.authentication.event :as auth]
            [shop.web.feature.authentication.view :as auth-view]
            [shop.web.validators :as v]))

(defn- enter! [res]
  (if (auth/accept-token! res)
    (do (auth/navigate-after-login!) nil)
    (command/outcome res)))

(defn- sign-in-form []
  (r/with-let [sign-in (form/create-form :sign-in)
               sign-in! (form/create-form-submission sign-in [_ {:keys [email password]} dispatch]
                          (dispatch (.then (command/request :bff :login
                                                            {:params {:app_id "client-app-id"
                                                                      :email (str/trim email)
                                                                      :password password}})
                                           enter!)))]
    [:form {:on-submit sign-in! :no-validate true}
     [form-ui/field sign-in :email {:id "sign-in-email" :label "Email" :type "email"
                                    :auto-complete "username" :validators [v/required v/email]}]
     [form-ui/field sign-in :password {:id "sign-in-password" :label "Password" :type "password"
                                       :auto-complete "current-password" :validators [v/required]}]
     [form-ui/error sign-in]
     [form-ui/submit-button sign-in {:label "Sign in" :busy-label "Signing in…"}]]))

(defn- create-account-form []
  (r/with-let [register (form/create-form :register)
               register! (form/create-form-submission register [_ {:keys [email password]} dispatch]
                           (dispatch (.then (command/request :bff :register
                                                             {:params {:email (str/trim email)
                                                                       :password password}})
                                            enter!)))]
    [:form {:on-submit register! :no-validate true}
     [form-ui/field register :email {:id "register-email" :label "Email" :type "email"
                                     :auto-complete "username"
                                     :validators [v/required v/email (v/length-between 1 254)]}]
     [form-ui/field register :password {:id "register-password" :label "Password" :type "password"
                                        :auto-complete "new-password"
                                        :validators [v/required (v/length-between 8 200)]}]
     [form-ui/error register]
     [form-ui/submit-button register {:label "Create account" :busy-label "Creating account…"}]]))

(defn- tab-button [tab shown label]
  [:button.nav-link {:type "button"
                     :class (when (= tab shown) "active")
                     :aria-pressed (= tab shown)
                     :on-click #(rf/dispatch [:auth/login-set :tab tab])}
   label])

(defn page []
  (r/with-let []
    (let [{:keys [tab]} @(rf/subscribe [:auth/login])]
      [:main.shop-door
       [:h1 "Shop"]
       (cond
         @(rf/subscribe [:auth/initialized?])
         [:<>
          [:div.nav.nav-underline
           [tab-button :sign-in tab "Sign in"]
           [tab-button :register tab "Create account"]]
          (if (= :register tab)
            [create-account-form]
            [sign-in-form])]

         @(rf/subscribe [:auth/unanswered?])
         [auth-view/session-unanswered]

         :else
         [:p {:role "status"} "Checking your session…"])])
    (finally (rf/dispatch [:auth/login-reset]))))
