# reagent-form

Use `reagent-form` to connect Reagent inputs to form state, show validation errors
and track a submission while it waits for a server. Each field returns a map you can
put directly on an input.

[Install `io.github.bangmodcloud/reagent-form`](../README.md#installation) ·
[Submit to a server](#send-the-form-to-a-server) · [Nested fields](#group-related-fields) ·
[Reset a form](#reset-a-form) · [API reference](#api-reference)

## Quick start

This sign-up form requires an email and two matching passwords. It takes a
`create-account!` function so you can try the validation before connecting a server.

```clojure
(ns example.signup
  (:require [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [clojure.string :as str]
            [reagent.core :as r]))

(defn required [value]
  (when (str/blank? value) "This field is required."))

(defn input [f field label type]
  [:div
   [:label label
    [:input (form-api/register-field f field {:type type :validators [required]})]]
   (when-let [error (form-api/get-field-display-error f field)]
     [:p {:role "alert"} error])])

(defn signup [create-account!]
  (r/with-let [f      (form/create-form :signup)
               submit (form/create-form-submission f [_ {:keys [email password confirm]} dispatch]
                        (if (= password confirm)
                          (dispatch (create-account! {:email email :password password}))
                          (dispatch "The passwords don't match.")))]
    (let [busy? (form-api/get-is-submitting f)]
      [:form {:on-submit submit}
       [input f :email "Email" "email"]
       [input f :password "Password" "password"]
       [input f :confirm "Repeat password" "password"]
       (when-let [error (form-api/get-form-display-error f)]
         [:p {:role "alert"} error])
       [:button {:type "submit" :disabled busy?}
        (if busy? "Creating account…" "Sign up")]])))
```

Render `[signup (fn [_] "This email is already in use.")]` in a view. Try submitting
empty fields, then different passwords, then matching ones with a valid email. Only
the last attempt calls the function and shows the simulated server error. Return
`nil` to simulate success.

`r/with-let` keeps the same form and the same submit handler across renders. Its bindings
run once, so the handler keeps the `create-account!` it was first given. In the render
body, `form/create-form` would make a new, empty form on every render, and typing would do
nothing.

`form/create-form` also registers the form globally. `(form/get-form :signup)` retrieves
it and throws if the ID is unknown. Reusing an ID replaces the registry entry. Components
holding the old form still use it, so choose distinct IDs for forms you need to look up
separately.

## Work with fields

`form-api/register-field` takes the form, a field name and a configuration map. Pass
`{}` for the defaults. The generated handlers do three things.

| Event | What happens |
| --- | --- |
| Focus | Touch the field and validate it. Errors can now appear. |
| Change | Read `event.target.value`, store it, mark the field touched and validate it. |
| Blur | Validate the stored value again. |

Each validator takes the raw value and returns `nil` for a valid value or an error
string. The first non-`nil` result wins. Use `nil` for success even if a predicate
would normally return `false`.

| Configuration | Effect |
| --- | --- |
| `:validators` | Functions to run in order. Defaults to `[]`. |
| `:default-value` | Fallback for a field without a stored or initial value. |
| `:id`, `:type` | Default to the field name and `"text"` respectively. |
| `:on-change`, `:on-focus`, `:on-blur` | Replace the corresponding handler. |
| `:value` | A non-`nil` value overrides the returned prop without writing to the form. |
| Other props | Passed through, including `:class`, `:placeholder` and accessibility attributes. |

### Displayed values and submitted values

An input can already show an initial value while the form still has no stored
value for that field. You can see the difference in a REPL with the aliases above.

```clojure
(def profile (form/create-form :profile {:initial-values {:city "Bangkok"}}))
(form-api/register-field profile :city {:default-value "Chiang Mai"})

(form-api/get-field-display-value profile :city)  ;; => "Bangkok"
(form-api/get-form-values profile)                ;; => {:city nil}
(form-api/touch profile :city)
(form-api/get-form-values profile)                ;; => {:city "Bangkok"}
```

On the first touch, the form stores the first non-`nil` value among the current value,
the initial value and the field default. Submission touches every registered field,
so untouched initial values reach the submit handler too. Keys in `:initial-values`
alone do not register fields.

`:initial-values` accepts a map or a dereferenceable value containing one. Use a
Reagent atom, reaction or cursor for reactive updates. Once a field stores a value,
that value takes precedence, `false` and an empty string included. Only `nil` falls back,
so storing `nil` in a field with an initial value displays the initial value again while
`nil` is submitted. Use another value, such as an empty string, for a field the user can clear.

### Custom controls

A checkbox needs `event.target.checked`. A date picker may call its handler with
a date directly. In both cases, store the value your submit handler should receive.

```clojure
(defn newsletter [f]
  [:label
   [:input (form-api/register-field f :newsletter
             {:type "checkbox"
              :default-value false
              :checked (boolean (form-api/get-field-display-value f :newsletter))
              :on-change #(form-api/change-field-value f :newsletter
                                                       (.. % -target -checked))})]
   "Send me news"])
```

This checkbox starts unchecked and submits `false` if the user leaves it alone. To start
it checked, create the form with `{:initial-values {:newsletter true}}`. Versions before
0.9.1 ignored a stored `false` here and kept the box checked.

Keep the `boolean` around the getter. On the first render it runs before `register-field`
has stored the default and returns `nil`. React would then treat the box as uncontrolled
and warn at the first click that it became controlled.

For a picker that accepts `:selected` and calls
`:on-change` with a `js/Date`, pass `:selected (form-api/get-field-display-value f :date)`
and `:on-change #(form-api/change-field-value f :date %)` in the config. Use the same
type for the initial value and format it when building the request.

## Submitting

`form/create-form-submission` is a macro. Its three bindings are the form, the
values map and a local `dispatch` function. You can destructure values or use `_`
for an unused binding.

The handler prevents the browser's default submit, touches and validates all
registered fields, and skips the body if any fail or a submission is already in
progress. Otherwise, **call `dispatch` exactly once before the body returns**.

| Pass to `dispatch` | Outcome |
| --- | --- |
| `nil` | Success. Clears the form error. |
| An error string | Failure. The string appears in `form-api/get-form-display-error`. |
| A promise resolving to either | Keeps `form-api/get-is-submitting` true and hides the old error until the promise settles. |

For async work, dispatch the promise immediately. Calling `dispatch` later inside
a callback leaves the submission unhandled. Missing or repeated calls, invalid
outcomes, exceptions and rejected promises mark the form failed and propagate an
error. For a promise, the handler returns a chained promise that tests can await.
Report expected failures by resolving to a message.

### Send the form to a server

If you also use [reagent-http-api](http-api.md), its `raw-execute` function gives
you one request's result on a core.async channel. Adapt it to the promise expected
by `signup`. This example assumes `POST /api/accounts` returns JSON or a 204 response.

```clojure
(ns example.accounts
  (:require [bangmod.http-api.core :as http]
            [clojure.core.async :as a]
            [example.signup :as signup]))

(http/defapi :accounts {:base-url "/api"}
  {:create {:method :post :uri "/accounts" :request-format :json}})

(defn create-account! [values]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http/raw-execute :accounts :create {:params values})
               (fn [{:keys [success? data]}]
                 (resolve (when-not success?
                            (or (get-in data [:response :message])
                                "Could not create the account."))))))))

(defn page []
  [signup/signup create-account!])
```

Keep the fallback message. A timeout may have no response, and a server may return
a null message. Resolving to `nil` in either case would report success.

## Group related fields

Use `form/FieldGroup` for a nested map. Both nested components accept a parent
form or a registered form ID as `:form`. The `:name` key determines where the
nested value appears on the parent.

```clojure
(defn address [parent]
  [form/FieldGroup {:form parent :name :billing}
   (fn [billing]
     [:fieldset
      [:legend "Billing address"]
      [input billing :street "Street" "text"]
      [input billing :city "City" "text"]])])
```

With the `input` component from the quick start, both fields are required.
A successful submission includes a map such as
`{:billing {:street "12 Main Road" :city "Bangkok"}}`.

## Add and remove rows

Use `form/FieldArray` for a vector of maps. Its child function receives an add
function, a remove function and the current sequence of row forms.

```clojure
(defn items [parent]
  [form/FieldArray {:form parent :name :items}
   (fn [add! remove-at! rows]
     [:div
      (doall
        (map-indexed
          (fn [i row]
            ^{:key (goog/getUid row)}
            [:div
             [:label "Item"
              [:input (form-api/register-field row :title
                        {:id (str "item-" i) :validators [required]})]]
             (when-let [error (form-api/get-field-display-error row :title)]
               [:p {:role "alert"} error])
             [:button {:type "button" :on-click #(remove-at! i)} "Remove"]])
          rows))
      [:button {:type "button" :on-click #(add!)} "Add item"]])])
```

Render `[items order]` inside a form created like this.

```clojure
(def order
  (form/create-form :order
    {:initial-values {:items [{:title "A"} {:title "B"} {:title "C"}]}}))
```

Remove the middle row and submit. The result is
`{:items [{:title "A"} {:title "C"}]}`. Calling `(add! {:title "D"})` appends a
row with `:title` already touched. The map supplies edits through `change-field-value`.
Validators supplied by the row's inputs become available when those inputs register.

Both nested components register one field on the parent. Parent validation asks
the nested forms to validate, and a nested error blocks submission. The first
error for the array is available from `(form-api/get-field-display-error order :items)`.

### Choose who removes the initial value

On each render the array fills missing rows to match the number of initial entries.
A growing reactive source can therefore add rows. Shrinking the source alone does
not remove existing row forms until you [reset the form](#reset-a-form).

| `:element-removal-strategy` | What to do when the user removes a row |
| --- | --- |
| `:both` (default) | Call `(remove-at! i)`. The array removes the form and hides that initial entry internally. Leave your source alone. |
| `:element-only` | Call `(remove-at! i)` and remove the same entry from your reactive source in the same handler. |

For `:element-only`, suppose `source` is the Reagent atom passed as `:initial-values`
and `:items` is a vector. To remove an entry from that vector, use
`:on-click #(remove-item! source remove-at! i)` with this helper.

```clojure
(defn remove-item! [source remove-at! i]
  (remove-at! i)
  (swap! source update :items
         (fn [xs] (into (subvec xs 0 i) (subvec xs (inc i))))))
```

Update the local source before waiting for a server. If the old entry survives
until the next render, the row can reappear. If you also shrink the source under
`:both`, the next row can lose its initial value.

## Reset a form

`(form-api/reset-form f)` takes a form back to its initial values. What was typed, the field
errors and the submission error are gone. Fields keep their validators. It is available in
versions after 0.10.1.

Use it for a "Clear" button, and to empty a form after a successful submit.

```clojure
(defn feedback [send!]
  (r/with-let [f      (form/create-form :feedback)
               submit (form/create-form-submission f [_ values dispatch]
                        (dispatch (.then (send! values)
                                         (fn [error]
                                           (or error (form-api/reset-form f))))))]
    [:form {:on-submit submit}
     [input f :message "Message" "text"]
     (when-let [error (form-api/get-form-display-error f)]
       [:p {:role "alert"} error])
     [:button {:type "submit" :disabled (boolean (form-api/get-is-submitting f))} "Send"]
     [:button {:type "button" :on-click #(form-api/reset-form f)} "Clear"]]))
```

Here `send!` returns a promise of `nil` or an error message, as `create-account!` does.
`reset-form` always returns `nil`, so it can be the last call in a `.then`: the submission
sees a success. Keep `:type "button"` on "Clear". Without it the button submits the form, and
a button of type `"reset"` doesn't change the form state.

A reset goes back to the **initial values, not to blank**. A field shows its current initial
value, else its `:default-value`. A value stored with `change-field-value` under a name that
no input registered is dropped.

Groups and arrays are reset too, at any depth. In an array, removed initial rows come back in
their original order, added rows disappear and edits are undone. The rows are new forms, so a
view that keys them by form, as above, mounts them again. You can also reset a single group or
row by passing its own form.

### Reset after saving a record

To keep what was just saved, put the initial values in a Reagent atom. **Update the source
first, then reset.** The rows then match the new source exactly.

```clojure
(defn edit-order [order save!]
  (r/with-let [source (r/atom order)
               f      (form/create-form :edit-order {:initial-values source})
               submit (form/create-form-submission f [_ values dispatch]
                        (dispatch (.then (save! values)
                                         (fn [error]
                                           (or error
                                               (do (swap! source merge values)
                                                   (form-api/reset-form f)))))))]
    [:form {:on-submit submit}
     [items f]
     [:button {:type "submit"} "Save"]
     [:button {:type "button" :on-click #(form-api/reset-form f)} "Undo changes"]]))
```

With a plain map as `:initial-values`, a reset after the save would show the old record again.
Under `:element-only` your source already lacks the rows you removed from it, so the array
returns to what the source holds now.

### What a reset leaves alone

- **A submission in flight.** It isn't cancelled, and `get-is-submitting` stays true until the
  result arrives, so a reset can't cause a double submit. If that submission fails, its error
  shows on the form you have just reset.
- **Registration.** Fields that are off screen stay registered and submit their initial values,
  and so do the rows of a hidden array. If a choice shows a field and the reset hides it again,
  call `(form-api/deregister-fields f k)` before the reset. Otherwise its validators can still
  block the submit.
- **What the form does not hold.** A chosen file stays in `<input type="file">`, a `:select`
  without an initial value or a default keeps showing the last choice, and unfinished text can
  stay in a number input. The form submits its own value, not what is on screen. Local
  component state stays as well.

For what the form does not hold, change the component's `:key` instead. That mounts a new
form. Do the same to switch to another record.

## API reference

`bangmod.form.core` creates and looks up forms, provides `FieldGroup` and `FieldArray`,
and builds the submit handler. All operations below come from `bangmod.form.api`
and take the form `f` first. Getters return values you can use directly in a view.

| Field operation | Result |
| --- | --- |
| `(register-field f k config)` | Registers or updates a field and returns input props. |
| `(deregister-fields f k)` | Removes the field and its validators. Also accepts a collection of names. Use when hiding a field should exclude it from submission. |
| `(get-field-display-value f k)` | Value shown with initial and default fallbacks. |
| `(get-raw-field-value f k)` | Stored value without fallbacks. |
| `(get-field-display-error f k)` | Error once touched, otherwise `nil`. |
| `(change-field-value f k value)` | Stores the value, marks the field touched and validates. |
| `(touch f k)` | Initializes the field on first touch and validates each time. |
| `(validate-field f k)` | Rechecks the raw value without marking the field touched. |

| Form operation | Result |
| --- | --- |
| `(get-initial-values f)` | Current contents of the initial values source. |
| `(get-form-values f)` | Map of stored values including nested maps and vectors. |
| `(get-all-fields-errors f)` | Sequence of `{:field k :error message}` entries for current errors. |
| `(validate-all-fields f)` | Touches and validates all fields. Returns the first error or `nil`. Useful before advancing a wizard. |
| `(get-is-submitting f)` | Truthy during submission. |
| `(get-form-display-error f)` | Submission error, hidden while submitting. |
| `(reset-form f)` | Returns the form to its initial values, with its groups and arrays, and clears all errors. Always returns `nil`. Doesn't cancel a submission in flight. |

### Lower-level submission handlers

`(form-api/handle-submit f on-submit)` builds an event handler that calls
`(on-submit values)`. Return `(form/create-success-submission-result)` or
`(form/create-failed-submission-result message)` directly or on a core.async read
port. These result vectors belong to this API. The macro takes `nil`, a string or
a promise through `dispatch`.

For a custom handler, `(form-api/start-submission f)` performs the same validation
and in-flight check. If it returns `nil`, stop. If it returns a values map, finish
with `(form-api/handle-form-submission-result f result)` to clear the submitting state.

### Keep large forms responsive

Read each field's display value and error in the component that renders it.
Reagent tracks those values separately. A component that reads all fields can
still re-render on every edit. Split sections into components and reserve
`get-form-values` for places that need the whole map. Groups and arrays expose
their combined values through reactions, so editing a row doesn't write the
parent form's state on each keystroke.
