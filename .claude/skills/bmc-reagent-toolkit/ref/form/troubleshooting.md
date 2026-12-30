# Form troubleshooting

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`.

Find the symptom or the error text, apply the fix, and read the linked file before changing more.
Error texts are quoted exactly, with a name in angle brackets, such as `<id>`, for the part that
varies.

| Symptom or error text | Cause and fix | Read |
| --- | --- | --- |
| Typing does nothing, or the form resets | `form/create-form` is in the render body. Make it an `r/with-let` binding. | [basic-form.md](basic-form.md) |
| `Use of undeclared Var bangmod.form.core/get-field-display-value`, or the same for `register-field` or another getter | Getters and field calls live in `bangmod.form.api`. Call `form-api/get-field-display-value`. | [api.md](api.md) |
| Submit does nothing and no error shows | A field whose input is off screen has an error. Look in `(form-api/get-all-fields-errors f)`. If that is empty and nothing is in flight, a validator returned `false`, which blocks the submit but is **left out of that list**. Make validators return nil or a string. | [conditional-fields.md](conditional-fields.md) |
| A hidden field still blocks the submit, or its value is still sent | Unmounting an input does not unregister it. Call `form-api/deregister-fields` in the handler that hides it. | [conditional-fields.md](conditional-fields.md) |
| "Next" in a wizard stops working after going back | `form-api/validate-all-fields` also checks the later step's fields. Check only the current step's fields. | [conditional-fields.md](conditional-fields.md) |
| An error shows as soon as a field gets focus | The default focus handler touches the field. Pass `:on-focus (fn [_])` and `:on-blur #(form-api/touch f k)`. | [basic-form.md](basic-form.md) |
| A cleared field shows its old value | nil was stored, so the initial value shows again. Store `""`. | [values.md](values.md) |
| The submit body gets nil, or `str/trim` throws in it | The field has no stored value, no initial value and no default. Give text fields `:default-value ""`. | [values.md](values.md) |
| A key from `:initial-values` is missing in the payload | Only registered fields are submitted. Take an ID from the component's arguments. In a row, register it: `(form-api/register-field row :id {})`. | [values.md](values.md), [nested.md](nested.md) |
| A number arrives as a string, or as a number only when the field was not edited | DOM inputs store strings. Give string initial values and parse in the submit body. | [values.md](values.md) |
| React warns that an uncontrolled input became controlled | `:checked` was nil on the first render. Wrap it in `boolean`. A nil `:value` on a text input does not cause this warning. | [custom-controls.md](custom-controls.md) |
| A checkbox submits `""` or `"false"`, ticked or not | The default `:on-change` reads `target.value`. Pass one that reads `checked`. | [custom-controls.md](custom-controls.md) |
| A select submits nil while it shows an option, or React warns that the `value` prop on `select` should not be null | It has no default and no initial value. Give it a `:default-value`. | [custom-controls.md](custom-controls.md) |
| An unticked box stays ticked, or `false` is submitted as `true` | The app runs a version before 0.9.1, which skipped `false` as if it were nil. | [upgrading.md](../app/upgrading.md) |
| `create-form-submission: dispatch was never called — the submission is unhandled` | A branch of the body has no `dispatch`, or `dispatch` runs in an async callback. Dispatch the promise before the body returns. | [submission.md](submission.md) |
| `create-form-submission: dispatch called more than once` | Two calls on one path. Compute the outcome first, then dispatch once. | [submission.md](submission.md) |
| `create-form-submission: dispatch expects nil (success), a string (error message) or a promise of either, got <value>` | `dispatch` got a response map, a boolean, a channel or a result vector such as `[:success]`. Convert it to nil or a string first. | [submission.md](submission.md) |
| `create-form-submission: a promise given to dispatch must resolve to nil (success), a string (error message) or a promise of either, got <value>` | The last `.then` returns the response or another value. Make it return nil or a string, as `outcome` does. | [submission.md](submission.md) |
| `create-form-submission expects a binding vector of exactly [form values dispatch], got <vector>` | A compile error. The vector needs exactly three names. Use `_` for the ones not needed. | [submission.md](submission.md) |
| A failed request closes the form as if it worked | The outcome was nil, because the response had no message. Add a fallback string. | [submission.md](submission.md) |
| The form error shows an exception's text | The body threw, or the promise rejected. Return expected failures as strings. | [submission.md](submission.md) |
| The form error contains `unrecognized request format` | The write endpoint has no `:request-format`. A DELETE needs one too. | [submission.md](submission.md) |
| A write that worked is reported as "Request failed." | The server answered 200, 201 or 202 with an empty body under `:response-format :json`. Answer 204 or declare `:text`. | [submission.md](submission.md) |
| The form sends the previous record's ID | `with-let` bindings do not run again when arguments change. Key the owner by the ID. | [submission.md](submission.md) |
| The form still holds the values after a successful submit | That is the default. Call `(form-api/reset-form f)` on success, or in 0.10.1 and older mount a new instance by changing the `:key`. | [reset.md](reset.md) |
| `Use of undeclared Var bangmod.form.api/reset-form` | The app runs version 0.10.1 or older. Upgrade, or change the component's `:key` instead. | [reset.md](reset.md) |
| After a save and a reset the form shows the old record, or the old rows | `:initial-values` is a plain map, or the source was updated after the reset. Use an `r/atom`, update it, then reset. | [reset.md](reset.md) |
| After a reset the submit does nothing | A choice had shown a required field, and the reset hid it again while it stays registered. Call `form-api/deregister-fields` before the reset. | [reset.md](reset.md) |
| After a reset a file input or a select still shows the last choice | The form does not hold it. Give the select a `:default-value`. For a file, change the `:key` instead of resetting. | [reset.md](reset.md) |
| `Form with id=<id> not found.` | `form/get-form`, or a group or array with a keyword `:form`, ran before `form/create-form` for that ID, or the ID is misspelled. | [api.md](api.md) |
| Values from another instance appear | Two mounted forms share an ID and code uses `form/get-form`. Give each its own ID. | [basic-form.md](basic-form.md) |
| `initial-values must be a map or something derefable (reagent atom/reaction/cursor, plain atom), got: <value>` | `:initial-values` got a vector, a string or another value. Pass a map or a Reagent atom holding one. | [basic-form.md](basic-form.md) |
| `Unsupported element-removal-strategy <value>` | `:element-removal-strategy` takes `:both` or `:element-only`. | [nested.md](nested.md) |
| After a row is removed, the rows below it show the wrong chosen file, focus or local state | Rows are keyed by index. Key them by `(goog/getUid row)`. | [nested.md](nested.md) |
| A removed row comes back | `:element-only` without dropping the entry from the source in the same handler. | [nested.md](nested.md) |
| A group's or array's edits are gone after hiding it and showing it again | It was unmounted and mounted again, which starts it over. Hide it with CSS. | [nested.md](nested.md) |
| Nested errors no longer block the submit | Code called `register-field` on the parent with the group's or array's name, which replaced its validators. | [nested.md](nested.md) |
| `Form submission error with no error message !!` | A lower-level handler got a failed result without a message. Pass one. | [submission.md](submission.md) |
| `Wrong result from form submission: <result>` | A `form-api/handle-submit` function returned something other than a result vector or a channel of one. nil and strings belong to `dispatch`, not here. | [submission.md](submission.md) |
| clj-kondo reports unresolved symbols in `create-form-submission` | It cannot expand the macro. Configure it once. | [setup.md](../setup.md) |
| `form/make-api` does not exist | It was removed in 0.4.0. Call the `form-api` functions with the form first. | [upgrading.md](../app/upgrading.md) |
