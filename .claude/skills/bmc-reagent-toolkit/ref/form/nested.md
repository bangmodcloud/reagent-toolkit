# Nested maps and repeating rows

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.
Uses: `required`, `text-field` and `submit-area` from [basic-form.md](basic-form.md).

`form/FieldGroup` puts a nested map into the form's values and `form/FieldArray` a vector of
maps whose rows the user adds and removes. Read this when the payload is not flat.

## Example

`send-order!` returns nil, an error string, or a promise of either.

```clojure
(defn order-form [send-order!]
  (r/with-let [f     (form/create-form :order {:initial-values {:billing {:city "Bangkok"}
                                                                :items   [{:id 7 :title "A"}]}})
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
               (form-api/register-field row :id {})
               ^{:key (goog/getUid row)}
               [:div
                [text-field row :title {:id (str "item-" (goog/getUid row)) :label "Item"
                                        :validators [required]}]
                [:button {:type "button" :on-click #(remove-at! i)} "Remove"]])
             rows))
         [:button {:type "button" :on-click #(add!)} "Add item"]])]
     [submit-area f "Send"]]))
```

It submits `{:billing {:city "Bangkok"} :items [{:id 7 :title "A"}]}`, with `:items []` when
there are no rows.

## Options

Both are components that take a props map and one child function.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:form` | Yes | None | The parent form, or the keyword ID it was created with. |
| `:name` | Yes | None | The key of the nested value in the parent's values. |
| `:element-removal-strategy` | No | `:both` | `FieldArray` only. `:both` or `:element-only`. Another value throws. |

| Component | Child function | Arguments |
| --- | --- | --- |
| `form/FieldGroup` | `(fn [group] hiccup)` | `group` is a form. Register the inputs on it. |
| `form/FieldArray` | `(fn [add! remove-at! rows] hiccup)` | `rows` is a sequence of forms, one per row. |

| `:element-removal-strategy` | To remove row `i` |
| --- | --- |
| `:both` (default) | Only call `(remove-at! i)`. Leave the source of the initial values alone. |
| `:element-only` | Call `(remove-at! i)` **and** drop entry `i` from the reactive source, synchronously in the same handler. |

For `:element-only`, where `source` is the Reagent atom passed as `:initial-values`:

```clojure
(defn remove-item! [source remove-at! i]
  (remove-at! i)
  (swap! source update :items
         (fn [xs] (vec (concat (take i xs) (drop (inc i) xs))))))
```

## Rules

- Register inputs on the nested form the child function receives, not on the parent. Nested
  errors block the parent's submit.
- **A row submits only its registered fields.** `(form-api/register-field row :id {})` registers
  `:id` without an input, so each row keeps the ID from its initial values. Without it the
  payload rows have no `:id`. An added row submits `:id nil`.
- Key rows by the row form, as `(goog/getUid row)` does, never by index. Registered fields show
  the right text either way. With index keys a removal leaves what a row holds outside the form,
  such as focus, a chosen file or `r/with-let` state, on the wrong row. `remove-at!` takes the
  current index.
- Give each row's inputs their own `:id`. The default is the field name, which repeats per row.
- `(add!)` appends an empty row. `(add! {:title "B"})` appends one with those values stored.
- Show row errors on the row's inputs. `(form-api/get-field-display-error f :items)` gives the
  first nested error, but only the next submit or validation of `f` updates it.
- A submit stops validating rows at the first one that has an error. Rows after it show their
  own errors once that one is fixed.
- The group and the array own the validators of their name. Do not call `register-field` on the
  parent with that name, or nested errors stop blocking the submit. Check a minimum number of
  rows in the submit body, as above.
- **Unmounting a group or array and mounting it again discards its edits** and starts over from
  the initial values. Hide it with CSS to keep them. Plain fields keep theirs.
- On each render the array adds rows until it has as many as the initial vector. So a growing
  reactive source adds rows, and shrinking the source removes none.
- `(form-api/reset-form f)` on the parent brings removed initial rows back, drops added rows and
  undoes edits. After a save, update the source first and then reset, and the rows match it. It
  needs a version later than 0.10.1. See [reset.md](reset.md).
- Under `:element-only`, drop the entry from the source in the same handler that calls
  `(remove-at! i)`. If the entry stays, the row comes back on the next render. Under `:both`,
  leave the source alone: also shrinking it can make the next row lose its initial value.
- `:element-removal-strategy` takes `:both` or `:element-only`. Another value throws
  `Unsupported element-removal-strategy <value>`.
- A keyword `:form` is looked up in the registry and throws `Form with id=<id> not found.` when
  no form has that ID. Only a keyword is looked up, so pass the form itself when its ID is a
  string.
- A nested form is a form like any other. The `form-api` calls work on it, and it can be the
  `:form` of another group or array.
- `create-form` and `create-form-submission` are `r/with-let` bindings. In the render body
  `create-form` makes a new empty form on every render, so every row and edit is lost.
- **Getters such as `get-field-display-error` live in `bangmod.form.api` (`form-api`)**, not in
  `bangmod.form.core` (`form`).

## Check

- Start with three rows, remove the middle one and submit. The payload holds the first and the
  third, each with its own ID.
- Submit with an empty required input in a row. The row shows the error and nothing is sent.
