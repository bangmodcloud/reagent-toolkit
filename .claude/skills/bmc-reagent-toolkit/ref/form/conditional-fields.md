# Hidden fields and wizards

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.
Uses: `required`, `text-field` and `submit-area` from [basic-form.md](basic-form.md).

A field stays registered after its input leaves the screen. Read this when a choice shows or
hides inputs, or when one form is filled in over several steps.

## A field that a choice hides

`place-order!` returns nil, an error string, or a promise of either.

```clojure
(defn buyer-fields [f]
  [:<>
   [:label
    [:input (form-api/register-field f :company?
              {:type "checkbox"
               :default-value false
               :checked (boolean (form-api/get-field-display-value f :company?))
               :on-change (fn [e]
                            (let [on? (.. e -target -checked)]
                              (form-api/change-field-value f :company? on?)
                              (when-not on? (form-api/deregister-fields f :tax-id))))})]
    "Buying for a company"]
   (when (form-api/get-field-display-value f :company?)
     [text-field f :tax-id {:id "tax-id" :label "Tax ID" :validators [required]}])])

(defn checkout-form [place-order!]
  (r/with-let [f      (form/create-form :checkout)
               place! (form/create-form-submission f [_ values dispatch]
                        (dispatch (place-order! values)))]
    [:form {:on-submit place! :no-validate true}
     [text-field f :email {:id "checkout-email" :label "Email" :validators [required]}]
     [buyer-fields f]
     [submit-area f "Place order"]]))
```

- **Unmounting an input does not unregister it.** Without the `deregister-fields` call, a hidden
  required field still blocks the submit, with its error out of sight, and a hidden value is
  still sent.
- Deregister in the handler that hides the field. `(form-api/deregister-fields f k)` drops the
  field, its value, its error and its validators. It also takes a collection of names.
- Showing the field again registers it again, empty or with its initial value.
- `(form-api/reset-form f)` unticks the box without running this handler, so `:tax-id` stays
  registered and blocks the submit. Deregister it first:
  `(do (form-api/deregister-fields f :tax-id) (form-api/reset-form f))`. It needs a version later
  than 0.10.1. See [reset.md](reset.md).
- With the box unticked the body gets `{:email "…" :company? false}`, with no `:tax-id` key.
- A hidden `form/FieldGroup` or `form/FieldArray` stays in the payload the same way. Deregister
  its name on the parent: `(form-api/deregister-fields f :billing)`.

## A wizard

Use one form for all steps. A plain field keeps its value and validators while its step is off
screen. `create-account!` returns nil, an error string, or a promise of either.

```clojure
(defn step-error
  "Touches the named fields, so that their errors show. Returns the first error or nil."
  [f ks]
  (doseq [k ks] (form-api/touch f k))
  (some #(form-api/get-field-display-error f %) ks))

(defn signup-wizard [create-account!]
  (r/with-let [f       (form/create-form :signup-wizard)
               step    (r/atom 1)
               create! (form/create-form-submission f [_ values dispatch]
                         (dispatch (create-account! values)))
               next!   (fn [e]
                         (.preventDefault e)
                         (when-not (step-error f [:email]) (reset! step 2)))]
    (if (= 1 @step)
      [:form {:on-submit next! :no-validate true}
       [text-field f :email {:id "wizard-email" :label "Email" :validators [required]}]
       [:button {:type "submit"} "Next"]]
      [:form {:on-submit create! :no-validate true}
       [text-field f :company {:id "wizard-company" :label "Company" :validators [required]}]
       [:button {:type "button" :on-click #(reset! step 1)} "Back"]
       [submit-area f "Create account"]])))
```

- Check a step with `step-error`, which looks only at that step's fields.
  `(form-api/validate-all-fields f)` touches and validates **every field registered so far**,
  also those of a later step the user came back from. Their errors then block "Next" while
  their inputs are off screen. Use it only where the user cannot go back, and continue on nil.
- Pass `step-error` only fields that are on screen. `touch`, `validate-field` and
  `change-field-value` on a deregistered name register it again, and its key returns to the
  payload as nil.
- Give the handler from `create-form-submission` to the last step only. A submit checks only the
  fields registered so far, so on an earlier step it would send a form without the later fields.
- The final submit validates the fields of every step. If it does nothing, look in
  `(form-api/get-all-fields-errors f)` for a field on another step.
- Validators return nil or an error string. For a validator that returns `false`, `step-error`
  and `validate-all-fields` give nil and `get-all-fields-errors` leaves the field out, although
  the submit stays blocked.
- A step that holds a `form/FieldGroup` or `form/FieldArray` loses its edits when it mounts
  again, as on "Back". Until then its values are still submitted. Hide such a step with CSS.

## Rules for both

- `create-form` and `create-form-submission` are `r/with-let` bindings. In the render body
  `create-form` makes a new empty form on every render, so each step or toggle starts empty.
- **`get-field-display-value`, `get-field-display-error` and the other getters live in
  `bangmod.form.api` (`form-api`)**, not in `bangmod.form.core` (`form`). They return plain
  values, so do not deref them.
- Keep the `boolean` on `:checked`. On the first render the getter gives nil, because
  `register-field` has not stored the default yet.

## Check

- Tick the box, type a tax ID, untick the box and submit. The payload has no `:tax-id`, and an
  empty tax ID does not block the submit.
- In the wizard go to step 2, back to step 1 and on again. "Next" still works, and the final
  submit sends the values of both steps.
