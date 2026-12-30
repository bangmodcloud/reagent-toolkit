# Create a form with validated fields

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `http` = `bangmod.http-api.core`, `r` = `reagent.core`, `str` = `clojure.string`.

Create a form, put inputs on it, validate them and show errors: read this for every new form. It
is the home of the helpers `required`, `text-field` and `submit-area`, which the other form files
use.

## Example

`save!` stands for the request. It returns nil for success, an error string, or a promise of
either. [submission.md](submission.md) sends a real one.

```clojure
(defn required [value]
  (when (str/blank? (str value)) "This field is required."))

(defn text-field [f k {:keys [id label] :as config}]
  [:div
   [:label {:for id} label]
   [:input (form-api/register-field f k (merge {:default-value ""} (dissoc config :label)))]
   (when-let [error (form-api/get-field-display-error f k)]
     [:p {:role "alert"} error])])

(defn submit-area [f label]
  [:<>
   (when-let [error (form-api/get-form-display-error f)]
     [:p {:role "alert"} error])
   [:button {:type "submit" :disabled (boolean (form-api/get-is-submitting f))} label]])

(defn rename-form [{:keys [id name]} save!]
  (r/with-let [f       (form/create-form :rename-project {:initial-values {:name name}})
               rename! (form/create-form-submission f [_ {:keys [name]} dispatch]
                         (dispatch (save! {:id id :name (str/trim name)})))]
    [:form {:on-submit rename! :no-validate true}
     [text-field f :name {:id "rename-name" :label "Name" :validators [required]}]
     [submit-area f "Rename"]]))
```

## Load the data first, then mount the form

The form reads `:initial-values` when it is created, so mount it only once the data is there.
`@result` is nil until the answer arrives. A later refresh of `result` does not overwrite what the
user typed.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail {:method :get :uri "/projects/:id"}})

(defn edit-project [id save!]
  (r/with-let [result (http/execute :projects :detail {:path-params {:id id}})]
    (let [{:keys [data error]} @result]
      (cond
        data  [rename-form data save!]
        error [:p {:role "alert"} "Could not load."]
        :else [:p "Loading…"]))
    (finally (http/unsubscribe! result))))
```

Render it as `^{:key id} [edit-project id save!]`. `with-let` bindings run once per mounted
instance, so without the key a new `id` keeps the old request, form and values.

## Options

`(form/create-form id)` or `(form/create-form id options)`. `id` is a keyword or a string.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:initial-values` | No | `{}` | A map of field name to value, or a Reagent atom, cursor or reaction holding one. A value that is neither a map nor derefable throws. |

`(form-api/register-field f k config)` returns the props for the element. Pass `{}` for the
defaults.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:validators` | No | `[]` | Functions of the stored value, run in order. Each returns nil when valid, else an error string. The first non-nil result is the error. |
| `:default-value` | No | nil | The value when nothing is stored and there is no initial value. |
| `:id` | No | The field name | The element ID. Set it when two forms on a page share a field name. |
| `:type` | No | `"text"` | The input type. The default is harmless on `:select` and `:textarea`. |
| `:on-focus` | No | `(form-api/touch f k)` | A handler that replaces the default. The default shows an empty required field's error **at once**. |
| `:on-change` | No | `(form-api/change-field-value f k event.target.value)` | A handler that replaces the default. |
| `:on-blur` | No | `(form-api/validate-field f k)` | A handler that replaces the default. |
| `:value` | No | The display value | A non-nil value overrides the returned `:value` prop. Nothing is stored. |
| Any other key | No | Not set | Passed to the element: `:class`, `:rows`, `:placeholder`, `:auto-complete`. |

## Rules

- **`create-form` and `create-form-submission` are `r/with-let` bindings.** In the render body
  `create-form` makes a new empty form on every render, so typing does nothing or the form resets.
  `create-form-submission` there builds a new handler on every render.
- **Getters and field calls live in `bangmod.form.api` (`form-api`), not in `bangmod.form.core`.**
  `form/register-field` and `form/get-field-display-value` do not exist. `form` creates forms
  and builds the submit handler. Everything that reads or changes a form is in `form-api`.
- Getters return plain values, not reactions, so do not deref them. Call them in the component
  that shows the value. Then a keystroke re-renders only that component.
- Call `register-field` in render, on every render, and put the result on the element. An input
  that never rendered is not registered, so it is neither validated nor submitted.
- Each render replaces the validators, so they may close over current data. To compare two
  fields, read the other with `form-api/get-raw-field-value`, or dispatch a message from the submit
  body.
- A validator that returns `false` blocks the submit **without showing an error**. Wrap
  predicates: `(when-not (valid? v) "…")`.
- Give text inputs `:default-value ""`, as `text-field` does. Without it a field with no initial
  value submits nil, and `str/trim` in the submit body throws.
- The default `:on-focus` touches the field, so an empty required field shows its error as soon
  as it gets focus. To keep the error hidden until the user leaves or edits the field, pass
  `:on-focus (fn [_])` and `:on-blur #(form-api/touch f k)`. A change always touches the field, so
  an error still shows while the user types.
- **An `:on-change` of your own replaces the default handler**, so it must store the value itself
  with `form-api/change-field-value`. Without that call the input cannot be typed in. `:on-focus`
  and `:on-blur` replace their defaults in the same way.
- A non-nil `:value` in the config replaces the returned `:value` prop only. Nothing is stored and
  nothing of it is submitted.
- `:no-validate true` on the `:form` stops browser checks from blocking the submit first.
- The submit body calls `dispatch` exactly once before it returns, with nil, an error string or a
  promise of either. Otherwise the handler throws. See [submission.md](submission.md).
- Keys that are only in `:initial-values` are not submitted. That is why `rename-form` takes `id`
  from its arguments. A value without an input can be stored with `form-api/change-field-value`. It
  is submitted too.
- `:initial-values` takes a map, or a Reagent atom, cursor or reaction that holds one. A value that
  is neither a map nor derefable, such as a vector or a string, throws
  `initial-values must be a map or something derefable`.
- The element `:id` defaults to the field name. Set `:id` when two forms on a page share a field
  name, or two elements get one ID.
- A successful submit keeps the values. `(form-api/reset-form f)` takes the form back to its
  initial values, and needs a version later than 0.10.1. Up to 0.10.1, or for another record, mount
  a new instance by changing the component's `:key`. See [reset.md](reset.md).
- Reusing a form ID replaces the registry entry, while components holding the old form keep
  using it. Give repeated forms distinct IDs, such as `(str "ship-" id)`. The registry never
  drops an entry, so do not make a new ID on every mount.

## Check

- Invalid input shows the field's error and the request is not sent.
- Untouched fields arrive in the payload with their initial or default values.
- Compile and test with the consuming project's own build.
