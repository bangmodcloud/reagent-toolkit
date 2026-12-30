# Form API

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`.

Every public call of the form module, for looking up a call shape, an option or an error text.
`form` creates forms and builds the submit handler, while **everything that reads or changes a
form is in `form-api`**: `form/register-field` and `form/get-field-display-value` do not exist.

## `bangmod.form.core` as `form`

| Call | Returns |
| --- | --- |
| `(form/create-form id)`, `(form/create-form id {:initial-values m})` | A new form. Also stores it in a global registry under `id`, replacing an earlier one. |
| `(form/get-form id)` | The latest form created with `id`. |
| `(form/create-form-submission f [form values dispatch] body…)` | Macro. A handler `(fn [event])` for `:on-submit`. A nil event is accepted. The body runs once per submit that passes validation with nothing in flight, and gets the form, the values map and `dispatch`. |
| `[form/FieldGroup {:form f :name k} (fn [group] hiccup)]` | Component. `group` is a nested form whose values are a map under `k`. |
| `[form/FieldArray {:form f :name k} (fn [add! remove-at! rows] hiccup)]` | Component. `rows` are nested forms whose values are a vector of maps under `k`. |
| `(form/create-success-submission-result)` | `[:success]`, for the lower-level handlers only. |
| `(form/create-failed-submission-result message)` | `[:failed message]`, for the lower-level handlers only. |

## `bangmod.form.api` as `form-api`

Every call takes the form `f` first. The module has no public reactions: getters return plain
values, and reading one in render subscribes that component.

| Call | Returns or does |
| --- | --- |
| `(form-api/register-field f k config)` | Registers or updates field `k`. Returns the props for its element: the config without `:validators` and `:default-value`, plus `:value`, the three handlers, `:id` and `:type`. |
| `(form-api/deregister-fields f k)` | Drops the field, its value, its error and its validators. `k` is a name or a collection of names. |
| `(form-api/get-field-display-value f k)` | The first non-nil of stored value, initial value and `:default-value`. |
| `(form-api/get-raw-field-value f k)` | The stored value only. Nil until the field is touched. |
| `(form-api/get-form-values f)` | A map of every field's stored value, nested maps and vectors included. A component that reads it re-renders on every edit. |
| `(form-api/get-initial-values f)` | The current initial values. |
| `(form-api/get-field-display-error f k)` | The field's error once it is touched, else nil. |
| `(form-api/get-all-fields-errors f)` | A sequence of `{:field k :error message}`, touched or not. Skips an error of `false`. |
| `(form-api/get-form-display-error f)` | The submission error. Nil while submitting. |
| `(form-api/reset-form f)` | Takes the form, its groups and its arrays back to the initial values and clears all errors. Always returns nil. Does not cancel a submission in flight. **Needs a version later than 0.10.1.** See [reset.md](reset.md). |
| `(form-api/get-is-submitting f)` | `true` while a submission is in flight. Nil before the first one, `false` after. |
| `(form-api/change-field-value f k v)` | Stores `v`, marks the field touched and validates it. `k` needs no input. |
| `(form-api/touch f k)` | The first time it stores the display value and marks the field touched. It always validates. |
| `(form-api/validate-field f k)` | Runs the validators on the stored value without touching, so the error can stay hidden. |
| `(form-api/validate-all-fields f)` | Touches and validates every field. Returns the first error or nil, and nil too if the only errors are `false`. |
| `(form-api/start-submission f)` | Touches and validates every field. Returns nil if a field has an error or a submission is in flight. Else marks the form submitting and returns the values. |
| `(form-api/handle-form-submission-result f result)` | Ends a submission. `result` is `[:success]` or `[:failed message]`. |
| `(form-api/handle-submit f (fn [values] result))` | A handler `(fn [event])`. The function returns one of those two results, or a core.async channel that delivers one. |

Ignore what `change-field-value`, `touch`, `validate-field` and `deregister-fields` return.
`form-api/-init-form`, `form-api/-set-nested-reset` and `form-api/make-field-subscription` are
internal.

## Options

`create-form`:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:initial-values` | No | `{}` | A map of field name to value, or something derefable holding one. Fields follow a Reagent atom, cursor or reaction. |

`register-field` config:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:validators` | No | `[]` | Functions of the stored value, run in order. Nil means valid, a string is the error. The first non-nil result wins. Every call replaces them. |
| `:default-value` | No | nil | The value when nothing is stored and there is no initial value. |
| `:id` | No | The field name | The element ID. |
| `:type` | No | `"text"` | The input type. |
| `:on-focus` | No | `(form-api/touch f k)` | A replacement handler. |
| `:on-change` | No | `(form-api/change-field-value f k event.target.value)` | A replacement handler. |
| `:on-blur` | No | `(form-api/validate-field f k)` | A replacement handler. |
| `:value` | No | The display value | A non-nil value, `false` included, replaces the returned `:value`. Nothing is stored. |
| Any other key | No | Not set | Passed through to the returned props. |

`FieldGroup` and `FieldArray` props:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:form` | Yes | None | The parent form, or its ID if that is a keyword. |
| `:name` | Yes | None | The key of the nested value on the parent. |
| `:element-removal-strategy` | No | `:both` | `FieldArray` only. `:both`: `(remove-at! i)` is enough. `:element-only`: also drop entry `i` from the reactive source of the initial values. |

`(add!)` appends an empty row, `(add! m)` one with the values of map `m` stored.
`(remove-at! i)` removes the row at index `i`.

## What `dispatch` takes

| Passed to `dispatch` | Result |
| --- | --- |
| nil | Success. Clears the form error. The handler returns nil. |
| A string | Failure. `form-api/get-form-display-error` returns it. The handler returns nil. |
| A promise of either | Submitting until it settles. The handler returns the chained promise. |
| Anything else, a second call, no call before the body returns, an exception, a rejection | The form is marked failed with the error's message, and the error is thrown or the promise rejects. |

## What throws

| Call | Message |
| --- | --- |
| `form/get-form`, and a group or array given a keyword `:form` | `Form with id=<id> not found.` |
| `form/create-form` | `initial-values must be a map or something derefable (reagent atom/reaction/cursor, plain atom), got: <value>` |
| `form/create-form-submission`, at compile time | `create-form-submission expects a binding vector of exactly [form values dispatch], got <vector>` |
| The submission handler | `create-form-submission: dispatch was never called — the submission is unhandled` |
| The submission handler | `create-form-submission: dispatch called more than once` |
| The submission handler | `create-form-submission: dispatch expects nil (success), a string (error message) or a promise of either, got <value>` |
| The returned promise, as a rejection | `create-form-submission: a promise given to dispatch must resolve to nil (success), a string (error message) or a promise of either, got <value>` |
| `form/FieldArray` | `Unsupported element-removal-strategy <value>` |

The lower-level handlers do not throw. They set the form error instead: the message of an
exception from the function, `Form submission error with no error message !!` for a failed
result without a message, and `Wrong result from form submission: <result>` for any other result.
`handle-submit` also logs `on-submit threw:` with the exception.
