# Checkbox, radio, select, number, file and picker inputs

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.
Uses: `text-field` and `submit-area` from [basic-form.md](basic-form.md).

The default change handler stores `event.target.value` and the returned props carry `:value`.
Read this for every control where one of the two does not fit.

## Example

`save-preferences!` returns nil, an error string, or a promise of either.

```clojure
(defn checkbox [f k label]
  [:label
   [:input (form-api/register-field f k
             {:type "checkbox"
              :default-value false
              :checked (boolean (form-api/get-field-display-value f k))
              :on-change #(form-api/change-field-value f k (.. % -target -checked))})]
   label])

(defn radio [f k value label]
  [:label
   [:input (form-api/register-field f k
             {:type "radio"
              :name (name k)
              :id (str (name k) "-" value)
              :value value
              :checked (= value (form-api/get-field-display-value f k))})]
   label])

(defn file-input [f k]
  [:input (-> (form-api/register-field f k
                {:type "file"
                 :on-change #(form-api/change-field-value f k (aget (.. % -target -files) 0))})
              (dissoc :value))])

(defn star-picker
  "Stands for any component that takes the current value and calls back with the new one."
  [{:keys [selected on-change]}]
  [:span
   (for [n (range 1 6)]
     ^{:key n} [:button {:type "button" :aria-pressed (= n selected) :on-click #(on-change n)}
                (str n)])])

(defn rating [f k]
  (let [props (form-api/register-field f k {:default-value 3})]
    [star-picker {:selected  (:value props)
                  :on-change #(form-api/change-field-value f k %)}]))

(defn whole-number [value]
  (when-not (re-matches #"\d+" (str value)) "Enter a whole number."))

(defn preferences [save-preferences!]
  (r/with-let [f     (form/create-form :preferences {:initial-values {:news true :plan "free"}})
               save! (form/create-form-submission f [_ values dispatch]
                       (dispatch (save-preferences! (update values :seats js/parseInt 10))))]
    [:form {:on-submit save! :no-validate true}
     [checkbox f :news "Send me news"]
     [radio f :plan "free" "Free"]
     [radio f :plan "pro" "Pro"]
     [:select (form-api/register-field f :role {:default-value "viewer"})
      [:option {:value "viewer"} "Viewer"]
      [:option {:value "editor"} "Editor"]]
     [text-field f :seats {:id "seats" :label "Seats" :type "number" :default-value "1"
                           :validators [whole-number]}]
     [rating f :stars]
     [submit-area f "Save"]]))
```

When nothing is changed, `save-preferences!` gets
`{:news true :plan "free" :role "viewer" :seats 1 :stars 3}`. Render the file input as
`[file-input f :avatar]` in a form that uploads.

## What each control needs

| Control | Stored value | What to pass |
| --- | --- | --- |
| Checkbox | `true` or `false` | An `:on-change` that reads `checked`, `:checked` wrapped in `boolean`, `:default-value false`. |
| Radio | The `:value` of the chosen radio | `:value`, `:checked`, one `:name` for the group and an `:id` for each radio. |
| `:select` | The option's `:value`, a string | A `:default-value` that is one of the options. |
| `:textarea` | A string | Nothing extra. It works like a text input. |
| Number input | A string | Validate the text and parse it in the submit body. |
| File input | A `File` | An `:on-change` that reads `files`, and `(dissoc :value)` on the result. |
| A component that calls back with a value | What it passes | An `:on-change` that stores the value, and the display value under the component's own prop. |

## Rules

- A control that has no `event.target.value` needs its own `:on-change`, and its own prop for the
  current value. With the default handler a checkbox stores the text of its `:value` prop, `""`
  or `"false"`, whether it is ticked or not.
- Keep the `boolean` on `:checked`. On the first render `:checked` is read before
  `register-field` has stored the default, so the getter gives nil, and React warns that an
  uncontrolled input became controlled.
- `false` is a value. With `:default-value false` this checkbox submits `false` when left alone,
  and an initial `true` can be unticked. Without a default or an initial value it submits nil.
- Radios of one field share its validators and default. Pass the same config to each, because
  every `register-field` call replaces both. Give the group one `:name` and each radio its own
  `:id`, because the default `:id` is the field name.
- Give a `:select` a `:default-value` or an initial value. With neither, nothing is stored, so
  nil is submitted although the browser shows the first option.
- DOM inputs store strings, with `:type "number"` and in a `:select` too. `"1"` above becomes a
  number only through `js/parseInt` in the submit body.
- `register-field` returns the display value as `:value`. `rating` passes it on under the prop
  name the component wants. A date picker plugs in the same way: it takes
  `:on-change #(form-api/change-field-value f :date %)` and the display value as its current
  value. Keep one type throughout and format it in the submit body.
- Keep the `(dissoc :value)` on a file input. Otherwise the stored `File` goes back onto the
  input as `:value`.
- A file input stores a `File`. Send it as the call option
  `:body (doto (js/FormData.) (.append "file" file))`. `:body` replaces `:params` and the
  endpoint's `:request-format`. Do not set Content-Type, because the browser adds the boundary.
  See [endpoints.md](../http-api/endpoints.md).
- **`get-field-display-value` lives in `bangmod.form.api` (`form-api`)**, like every getter.
  `form/get-field-display-value` does not exist.
- `create-form` and `create-form-submission` are `r/with-let` bindings. In the render body
  `create-form` makes a new empty form on every render, so a click on a box or radio is lost.

## Check

- Leave a checkbox that has no initial value alone and submit. The payload holds `false`, not nil
  and not a string.
- Untick a box that started ticked. It stays unticked and submits `false`.
- Leave the select alone and submit. The payload holds its default.
