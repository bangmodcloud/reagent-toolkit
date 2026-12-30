# Clear a form, or reset it after a submit

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`, `str` = `clojure.string`.
Uses: `required`, `text-field` and `submit-area` from [basic-form.md](basic-form.md).

`(form-api/reset-form f)` takes a form back to its initial values, groups and array rows included.
Read this for a "Clear" or "Undo" button, and for a form that starts over after a successful
submit. **It needs a version later than 0.10.1.** In 0.10.1 and older it does not exist, and the
only way to clear a form is to change the `:key` of the component that creates it.

## Clear button, and an empty form after a success

`send!` returns a promise of nil or an error string, as
`(.then (request …) outcome)` in [submission.md](submission.md) does.

```clojure
(defn feedback-form [send!]
  (r/with-let [f     (form/create-form :feedback)
               send  (form/create-form-submission f [_ {:keys [message]} dispatch]
                       (dispatch (.then (send! (str/trim message))
                                        (fn [error]
                                          (or error (form-api/reset-form f))))))]
    [:form {:on-submit send :no-validate true}
     [text-field f :message {:id "feedback-message" :label "Message" :validators [required]}]
     [submit-area f "Send"]
     [:button {:type "button" :on-click #(form-api/reset-form f)} "Clear"]]))
```

## Edit form that stays open after saving

The initial values are in a Reagent atom. On success the atom gets what was saved, and then the
form is reset. `save!` returns a promise of nil or an error string.

```clojure
(defn edit-profile [profile save!]
  (r/with-let [source  (r/atom profile)
               f       (form/create-form :edit-profile {:initial-values source})
               submit! (form/create-form-submission f [_ values dispatch]
                         (dispatch (.then (save! values)
                                          (fn [error]
                                            (or error
                                                (do (swap! source merge values)
                                                    (form-api/reset-form f)))))))]
    [:form {:on-submit submit! :no-validate true}
     [text-field f :name {:id "profile-name" :label "Name" :validators [required]}]
     [submit-area f "Save"]
     [:button {:type "button" :on-click #(form-api/reset-form f)} "Undo changes"]]))
```

## What a reset does

| Part of the form | After the reset |
| --- | --- |
| A registered field | Nothing stored, no error, not touched. It shows its current initial value, else its `:default-value`, and submits that. Validators and default stay. |
| A value stored under a name that was never registered | Gone. |
| The submission error | Gone. |
| `form/FieldGroup` | Reset like a form, at any depth. |
| `form/FieldArray`, `:both` | One new row for each entry of the source. Removed initial rows are back in their original order, added rows and edits are gone. |
| `form/FieldArray`, `:element-only` | The same, over what the source holds **now**. Entries your handler dropped from it stay dropped. |
| `form-api/get-is-submitting` | Unchanged. |

`(form-api/reset-form row)` or `(form-api/reset-form group)` resets one nested form only. A row
added with `(add! m)` becomes empty, because `m` is not an initial value.

## Rules

- **A reset goes back to the initial values, not to blank.** For a form that clears to empty, do
  not pass the record as `:initial-values`.
- **With a plain map as `:initial-values`, a reset after a save shows the old record again.** Put
  the values in an `r/atom` and update it with what was saved, as `edit-profile` does.
- **Update the source first, then reset**, in the same handler. In the other order the array has
  already made its rows for the old source, and a shorter source removes none of them.
- The source must be a Reagent atom, cursor or reaction. Groups and arrays do not notice a change
  in a plain `clojure.core` atom, so a reset gives them the old values.
- **Do the reset in the `.then`, only on success, and still return the outcome.** `reset-form`
  always returns nil, and nil is success for `dispatch`. So `(or error (form-api/reset-form f))` is
  right, while a `.then` that ends in `reset-form` on every path reports a failed request as a
  success. Never call `dispatch` in the `.then`.
- A reset does not cancel a submission in flight. The form stays submitting until the result
  arrives, and a failure then shows its error on the form that was just reset.
- **Fields stay registered.** If a choice shows a required field and the reset hides it again, it
  still blocks the submit with its error out of sight. Deregister it first, in the same handler:
  `(do (form-api/deregister-fields f :tax-id) (form-api/reset-form f))`.
- A group or array that is off screen but not deregistered submits its initial values after a
  reset, with the fields its rows had before. An entry that never had a row on screen is
  submitted as it is in the source, with every key.
- Give the button `:type "button"`. Without it the button submits the form. `:type "reset"` does
  not change the form's state.
- **A reset cannot clear what the form does not hold.** A chosen file stays in the file input, a
  `:select` with neither an initial value nor a `:default-value` keeps showing the last choice, and
  unfinished text can stay in a number input, while the form has gone back to its own value. State
  in `r/with-let` or `r/atom` stays too, except inside array rows keyed by `(goog/getUid row)`. If
  such things must go, change the component's `:key` instead of calling `reset-form`.
- Changing the `:key` is also right for another record: `^{:key id} [edit-profile profile save!]`.
- `reset-form` is in `bangmod.form.api` (`form-api`), not in `bangmod.form.core` (`form`).

## Check

- Type into every field, clear, and submit. The payload holds the initial and default values.
- Remove the first row, reset and submit. The payload holds every initial row in its old order.
- Let a request fail. The form stays filled and shows the error.
