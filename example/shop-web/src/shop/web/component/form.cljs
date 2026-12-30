(ns shop.web.component.form
  "The visible parts of a `bangmod.form`: a labelled field, the form-level error, the button."
  (:require [bangmod.form.api :as form-api]))

(defn field
  "A labelled control for `field-name`, with its error under it. `config` is `register-field`'s,
   with an `:id` unique on the page, plus `:label`, `:control` (`:input` when absent) and, for a
   `:select`, `:options` as `[value label]` pairs."
  [form field-name {:keys [id label control options] :or {control :input} :as config}]
  (let [error (form-api/get-field-display-error form field-name)
        error-id (str id "-error")
        props (form-api/register-field form field-name
                                       (cond-> (assoc (dissoc config :label :control :options)
                                                      :default-value "")
                                         error (assoc :class "is-invalid"
                                                      :aria-invalid true
                                                      :aria-describedby error-id)))]
    [:div.shop-field
     [:label.form-label {:for id} label]
     (if (= :select control)
       [:select.form-select props
        (for [[value text] options]
          ^{:key value} [:option {:value value} text])]
       [control (update props :class #(str "form-control " %))])
     (when error
       [:p.invalid-feedback {:id error-id} error])]))

(defn error
  "Why the last submission was refused, if it was."
  [form]
  (when-let [message (form-api/get-form-display-error form)]
    [:p.alert.alert-danger {:role "alert"} message]))

(defn submit-button
  "The form's button, disabled while a submission is under way. `:kind` is a Bootstrap button class,
   `btn-primary` when absent; `:busy?` disables it for a reason of the screen's own."
  [form {:keys [label busy-label kind busy?] :or {kind "btn-primary"}}]
  (let [busy? (or busy? (form-api/get-is-submitting form))]
    [:button.btn {:type "submit" :class kind :disabled busy?}
     (if busy? busy-label label)]))

(defn action
  "A form with nothing to fill in: one button, and the reason under it when it is refused.
   `button` is `submit-button`'s."
  [form on-submit button]
  [:form.shop-action {:on-submit on-submit}
   [submit-button form button]
   [error form]])
