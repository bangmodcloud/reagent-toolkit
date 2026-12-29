# Form reference

`bangmod.form.core` as `form` and `bangmod.form.api` as `fields`, version 0.10.0. Examples use
`request`, `outcome`, `required`, `text-field`, `submit-area` and `rename-form` from
[SKILL.md](../SKILL.md#form-that-sends-a-command).

- [API](#api)
- [Create a form](#create-a-form)
- [Register fields](#register-fields)
- [Which value do I get?](#which-value-do-i-get)
- [Custom controls](#custom-controls)
- [Submission](#submission)
- [Nested fields and rows](#nested-fields-and-rows)
- [Hidden fields and wizards](#hidden-fields-and-wizards)
- [Common mistakes](#common-mistakes)

## API

Getters return plain values, not reactions. Call them in the component that shows the value,
so a keystroke re-renders only that component.

| Call | Result |
| --- | --- |
| `(form/create-form id)`, `(form/create-form id {:initial-values m})` | A form, also registered globally under `id`. |
| `(form/get-form id)` | The latest form created with `id`. Throws if none. |
| `(form/create-form-submission f [form values dispatch] …)` | Macro. An `:on-submit` handler. |
| `[form/FieldGroup {:form f :name k} (fn [group] …)]` | Nested map under `k`. |
| `[form/FieldArray {:form f :name k} (fn [add! remove-at! rows] …)]` | Nested vector of maps under `k`. |
| `(fields/register-field f k config)` | Input props. |
| `(fields/deregister-fields f k)` | Drops a field, its value and validators. Also takes a collection of names. |
| `(fields/get-field-display-value f k)` | Value with fallbacks. |
| `(fields/get-raw-field-value f k)` | Stored value only. |
| `(fields/get-form-values f)` | Map of stored values, nested ones included. |
| `(fields/get-initial-values f)` | Current initial values. |
| `(fields/get-field-display-error f k)` | Error once the field is touched, else nil. |
| `(fields/get-all-fields-errors f)` | `{:field k :error message}` entries, touched or not. Skips an error of `false`. |
| `(fields/get-form-display-error f)` | Submission error, nil while submitting. |
| `(fields/get-is-submitting f)` | Truthy while a submission is in flight. |
| `(fields/change-field-value f k v)` | Stores, touches and validates. |
| `(fields/touch f k)` | First time stores the fallback value. Always validates. |
| `(fields/validate-field f k)` | Validates without touching, so the error can stay hidden. |
| `(fields/validate-all-fields f)` | Touches and validates all. First error or nil. |

## Create a form

- Create it in `with-let`, once per owner. Reusing an ID replaces the registry entry, while
  components holding the old form keep using it. Give repeated forms distinct IDs, such as
  `(str "ship-" id)`.
- `:initial-values` is a map, or a Reagent atom, cursor or reaction holding one.
- There is no reset, and a successful submit keeps the values. To clear, mount a new
  instance: change the component's `:key`.

Load first, then mount the form, so that its initial values are there at creation. Later
refreshes of `result` do not overwrite what the user typed.

```clojure
(defn edit-project [id]
  (r/with-let [result (http/execute :projects :detail {:path-params {:id id}})]
    (let [{:keys [data error]} @result]
      (cond
        data  [rename-form data]
        error [:p {:role "alert"} "Could not load."]
        :else [:p "Loading…"]))
    (finally (http/unsubscribe! result))))
```

Render it as `^{:key id} [edit-project id]`.

## Register fields

Call `register-field` in render, on every render, and put the result on the element.

| Config | Effect |
| --- | --- |
| `:validators` | Functions of the raw value, run in order. Return nil when valid, else an error string. First non-nil wins. |
| `:default-value` | Fallback when nothing is stored and there is no initial value. |
| `:id`, `:type` | Default to the field name and `"text"`, which is harmless on `:select` and `:textarea`. Set `:id` when two forms on a page share a name. |
| `:on-focus`, `:on-change`, `:on-blur` | Replace the default handler. |
| `:value` | A non-nil value overrides the returned prop. Nothing is stored. |
| Anything else | Passed to the element: `:class`, `:rows`, `:placeholder`, `:auto-complete`. |

| Event | Default handler |
| --- | --- |
| Focus | `touch`, so an empty required field shows its error **at once** |
| Change | `change-field-value` with `event.target.value` |
| Blur | `validate-field` |

- A validator that returns `false` blocks the submit **without showing an error**. Wrap
  predicates: `(when-not (valid? v) "…")`.
- Each render replaces the validators, so they may close over current data. To compare two
  fields, read the other with `get-raw-field-value`, or dispatch a message from the submit body.
- To show errors only after leaving a field, pass `:on-focus (fn [_])` and
  `:on-blur #(fields/touch f k)`.
- `:no-validate true` on the `:form` stops browser checks from blocking the submit first.
- A value without an input can be stored with `change-field-value`. It is submitted too.

## Which value do I get?

The display value is the first that is **not nil** of stored value, initial value and
`:default-value`. `false` and `""` count as values. The raw value is the stored one and is nil
until the field is touched. The first touch stores the display value, and a submit touches
every registered field, so the submit body gets initial and default values.

| Stored | Initial | Default | Displayed | Submitted |
| --- | --- | --- | --- | --- |
| – | `"A"` | `""` | `"A"` | `"A"` |
| – | – | `""` | `""` | `""` |
| – | – | – | nil | **nil**, on which `str/trim` throws |
| – | `false` | `true` | `false` | `false` |
| `false` | `true` | any | `false` | `false` |
| `""` | `"A"` | any | `""` | `""` |
| nil | `"A"` | any | **`"A"`** | **nil** |

- The last row is a trap: never store nil to clear a field that has an initial value. Store
  `""` or another marker and convert it in the submit body.
- Keys that are only in `:initial-values` are not submitted. Add an ID from the component's
  arguments, not from the form.
- DOM inputs store strings, with `:type "number"` and in a `:select` too. Parse in the body.

## Custom controls

A control that has no `event.target.value` needs its own `:on-change`, and its own prop for
the current value. Keep the `boolean`: on the first render `:checked` is read before
`register-field` has stored the default, so the getter gives nil. This checkbox submits `false`
when left alone, and an initial `true` can be unticked.

```clojure
(defn checkbox [f k label]
  [:label
   [:input (fields/register-field f k
             {:type "checkbox"
              :default-value false
              :checked (boolean (fields/get-field-display-value f k))
              :on-change #(fields/change-field-value f k (.. % -target -checked))})]
   label])

(defn radio [f k value label]
  [:label
   [:input (fields/register-field f k
             {:type "radio"
              :name (name k)
              :id (str (name k) "-" value)
              :value value
              :checked (= value (fields/get-field-display-value f k))})]
   label])

(defn file-input [f k]
  [:input (-> (fields/register-field f k
                {:type "file"
                 :on-change #(fields/change-field-value f k (aget (.. % -target -files) 0))})
              (dissoc :value))])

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
     [:select (fields/register-field f :role {:default-value "viewer"})
      [:option {:value "viewer"} "Viewer"]
      [:option {:value "editor"} "Editor"]]
     [text-field f :seats {:id "seats" :label "Seats" :type "number" :default-value "1"
                           :validators [whole-number]}]
     [submit-area f "Save"]]))
```

- `save-preferences!` returns nil, an error string, or a promise of either.
- Radios of one field share its validators and default. Pass the same config to each.
- A date picker or other component that calls back with a value takes
  `:on-change #(fields/change-field-value f :date %)` and `get-field-display-value` as its
  current value. Keep one type throughout and format it in the submit body.
- A file input stores a `File`. Send it as `:body` with a `js/FormData`.

## Submission

On submit the handler prevents the browser default, touches and validates every registered
field, and stops if any has an error or a submission is in flight. Otherwise it runs the body
once. The binding vector takes exactly three names, and each may destructure.

| Passed to `dispatch` | Result |
| --- | --- |
| nil | Success. Clears the form error. |
| A string | Failure, shown by `get-form-display-error`. |
| A promise of either | Submitting until it settles. The handler returns the chained promise. |
| Anything else, a second call, no call, an exception, a rejection | The form is marked failed **and** the error is thrown or rejected. |

- Call `dispatch` exactly once, on every branch, **before the body returns**. Calling it from a
  later callback counts as no call.
- Return expected failures as strings with a fallback. A nil message reports success.
- A server error can only be shown on the form, not on a single field.

### Use the response

Do the work in `.then` and still return the outcome.

```clojure
(defn new-project []
  (r/with-let [f       (form/create-form :new-project)
               create! (form/create-form-submission f [_ {:keys [name]} dispatch]
                         (dispatch
                           (.then (request :projects :create {:params {:name (str/trim name)}})
                                  (fn [{:keys [success? data] :as result}]
                                    (when success?
                                      (router/navigate!
                                        (router/url-for :projects/detail :id (:id data))))
                                    (outcome result)))))]
    [:form {:on-submit create! :no-validate true}
     [text-field f :name {:id "new-name" :label "Name" :validators [required]}]
     [submit-area f "Create"]]))
```

To refresh an HTTP read instead, call
`(http/execute :projects :detail {:path-params {:id id}})` in that `when`.

### Command button

A form without fields gives a button the same error and in-flight handling.

```clojure
(defn remove-button [id]
  (r/with-let [f       (form/create-form (str "remove-" id))
               remove! (form/create-form-submission f [_ _ dispatch]
                         (dispatch (.then (request :projects :remove {:path-params {:id id}})
                                          outcome)))]
    [:form {:on-submit remove!}
     [submit-area f "Delete"]]))
```

### Lower-level handlers

Prefer the macro. `(fields/handle-submit f (fn [values] result))` takes
`(form/create-success-submission-result)`, `(form/create-failed-submission-result message)`
or a core.async channel of either. `(fields/start-submission f)` runs the same checks and
returns the values or nil. After a map, finish with
`(fields/handle-form-submission-result f result)`. Never pass these results to `dispatch`.

## Nested fields and rows

The child function receives nested forms. Register inputs on those. `:form` takes the parent
form, or its registry ID if that is a keyword. Nested errors block the parent's submit.

```clojure
(defn order-form [send-order!]
  (r/with-let [f     (form/create-form :order {:initial-values {:billing {:city "Bangkok"}
                                                                :items   [{:title "A"}]}})
               send! (form/create-form-submission f [_ {:keys [items] :as order} dispatch]
                       (dispatch (if (empty? items)
                                   "Add at least one item."
                                   (send-order! order))))]
    [:form {:on-submit send! :no-validate true}
     [form/FieldGroup {:form f :name :billing}
      (fn [billing]
        [text-field billing :city {:id "billing-city" :label "City"}])]
     [form/FieldArray {:form f :name :items}
      (fn [add! remove-at! rows]
        [:div
         (doall
           (map-indexed
             (fn [i row]
               ^{:key (goog/getUid row)}
               [:div
                [text-field row :title {:id (str "item-" (goog/getUid row)) :label "Item"
                                        :validators [required]}]
                [:button {:type "button" :on-click #(remove-at! i)} "Remove"]])
             rows))
         [:button {:type "button" :on-click #(add!)} "Add item"]])]
     [submit-area f "Send"]]))
```

- Submits `{:billing {:city "…"} :items [{:title "…"}]}`, with `:items []` for no rows.
- Key rows by the row form, never by index. `remove-at!` takes the current index.
- `(add!)` appends an empty row. `(add! {:title "B"})` appends one with those values stored.
- Show row errors on the row's inputs. `(fields/get-field-display-error f :items)` gives the
  first nested error but is only updated by the next submit or validation of `f`.
- The array owns its validators. Check a minimum number of rows in the submit body, as above.
- **Unmounting a group or array and mounting it again discards its edits** and starts over from
  the initial values. Hide it with CSS to keep them. Plain fields keep theirs.

On each render the array adds rows until it has as many as the initial vector, so a growing
reactive source adds rows. Shrinking the source removes none.

| `:element-removal-strategy` | To remove row `i` |
| --- | --- |
| `:both` (default) | Only call `(remove-at! i)`. Leave the source alone. |
| `:element-only` | Call `(remove-at! i)` **and** drop entry `i` from the reactive source, synchronously in the same handler. |

## Hidden fields and wizards

Unmounting an input does not unregister it, so a hidden required field still blocks the
submit and a hidden value is still sent. Deregister it in the handler that hides it. Showing
it again registers it again, empty or with its initial value.

```clojure
(defn buyer-fields [f]
  [:<>
   [:label
    [:input (fields/register-field f :company?
              {:type "checkbox"
               :default-value false
               :checked (boolean (fields/get-field-display-value f :company?))
               :on-change (fn [e]
                            (let [on? (.. e -target -checked)]
                              (fields/change-field-value f :company? on?)
                              (when-not on? (fields/deregister-fields f :tax-id))))})]
    "Buying for a company"]
   (when (fields/get-field-display-value f :company?)
     [text-field f :tax-id {:id "tax-id" :label "Tax ID" :validators [required]}])])
```

For a wizard use one form for all steps. Before advancing call
`(fields/validate-all-fields f)` and continue on nil. It covers every field registered so far.

## Common mistakes

| Symptom | Cause and fix |
| --- | --- |
| Typing does nothing or the form resets | `create-form` is in the render body. Move it to `with-let`. |
| Submit does nothing and no error shows | Look for a hidden field in `get-all-fields-errors`. If that is empty and nothing is in flight, a validator returned `false`, which blocks the submit but is **left out of that list**. Check the validators themselves and make them return nil. |
| A cleared field shows its old value | nil was stored. Store `""`. |
| React warns that an uncontrolled input became controlled | `:value` or `:checked` was nil at first. Give text fields `:default-value ""` and wrap `:checked` in `boolean`. |
| A checkbox submits `"on"` | The default `:on-change` reads `target.value`. Use `checked`. |
| "dispatch was never called" | A branch without `dispatch`, or a call from an async callback. Dispatch the promise. |
| A failed request closes the form as if it worked | The outcome was nil. Add a fallback message. |
| The wrong row loses its text | Rows are keyed by index. |
| Values from another instance appear | Two mounted forms share an ID and code uses `get-form`. |
