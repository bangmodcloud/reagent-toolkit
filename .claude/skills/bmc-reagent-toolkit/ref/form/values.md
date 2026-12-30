# Get the right value: displayed, stored and submitted

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `r` = `reagent.core`, `str` = `clojure.string`.
Uses: `required`, `text-field` and `submit-area` from [basic-form.md](basic-form.md).

A field has a stored value, an initial value and a default. Read this when a field shows one
value and submits another, when a field can be cleared, or when a value is `false` or a number.

## Example

A field that can be cleared, a number, and an ID that is not a field. `save-account!` returns
nil, an error string, or a promise of either.

```clojure
(defn account-form [{:keys [id nickname seats]} save-account!]
  (r/with-let [f     (form/create-form :account {:initial-values {:nickname nickname
                                                                  :seats    (str seats)}})
               save! (form/create-form-submission f [_ {:keys [nickname seats]} dispatch]
                       (dispatch (save-account! {:id       id
                                                 :nickname (when-not (str/blank? nickname)
                                                             (str/trim nickname))
                                                 :seats    (js/parseInt seats 10)})))]
    [:form {:on-submit save! :no-validate true}
     [text-field f :nickname {:id "account-nickname" :label "Nickname"}]
     [:button {:type "button" :on-click #(form-api/change-field-value f :nickname "")}
      "Clear nickname"]
     [text-field f :seats {:id "account-seats" :label "Seats" :type "number"
                           :validators [required]}]
     [submit-area f "Save"]]))
```

## Which value do I get?

The display value is the first that is **not nil** of stored value, initial value and
`:default-value`. `false` and `""` count as values. Only nil means "not set".

| Stored | Initial | Default | Displayed | Submitted |
| --- | --- | --- | --- | --- |
| not set | `"A"` | `""` | `"A"` | `"A"` |
| not set | not set | `""` | `""` | `""` |
| not set | not set | not set | nil | **nil**, on which `str/trim` throws |
| not set | `false` | `true` | `false` | `false` |
| `false` | `true` | any | `false` | `false` |
| `""` | `"A"` | any | `""` | `""` |
| nil | `"A"` | any | **`"A"`** | **nil** |

| Call, all in `form-api` | Gives |
| --- | --- |
| `(form-api/get-field-display-value f k)` | The display value. Use it for what the screen shows. |
| `(form-api/get-raw-field-value f k)` | The stored value only. Nil until the field is touched. |
| `(form-api/get-form-values f)` | A map of the stored values, nested ones included. |
| `(form-api/get-initial-values f)` | The current initial values. |

At a REPL:

```text
(def profile (form/create-form :profile {:initial-values {:city "Bangkok"}}))
(form-api/register-field profile :city {:default-value "Chiang Mai"})
(form-api/get-field-display-value profile :city)  ;; => "Bangkok"
(form-api/get-form-values profile)                ;; => {:city nil}
(form-api/touch profile :city)
(form-api/get-form-values profile)                ;; => {:city "Bangkok"}
```

## Rules

- The first touch stores the display value. The default focus handler touches its field, and a
  submit touches every registered field. So the submit body gets the initial and default values
  of fields the user never visited.
- **Never store nil to clear a field that has an initial value.** That is the last table row: the
  screen shows the initial value again while nil is submitted. Store `""` or another marker, as
  "Clear nickname" does, and convert it in the submit body.
- A field with no stored value, no initial value and no default submits nil. Give every text
  field `:default-value ""`. `text-field` does.
- A nil initial value counts as not set, so the default applies. Above, a nil `nickname` shows
  and submits `""`.
- Keys that are only in `:initial-values` are **not submitted**. Only registered fields and
  values stored with `form-api/change-field-value` are. Add an ID from the component's arguments,
  as `id` above, not from the form.
- DOM inputs store strings, with `:type "number"` and in a `:select` too. Parse in the body.
- An untouched field submits its initial value unchanged, while an edited one submits a string.
  Give DOM inputs string initial values, as `(str seats)` above. Otherwise the body gets a number
  when the field was not edited and a string when it was.
- Validators get the stored value. It can be nil, so make them accept nil, as `required` does
  with `(str value)`.
- `get-form-values` and `get-raw-field-value` give nil for a field that was never touched. For a
  live preview read `form-api/get-field-display-value`.
- When `:initial-values` is a Reagent atom, cursor or reaction, a field with nothing stored
  follows it. A stored value always wins.
- A non-nil `:value` in the `register-field` config, `false` included, replaces the returned
  `:value` prop only. Nothing is stored and nothing of it is submitted.
- **The getters live in `bangmod.form.api` (`form-api`).** `form/get-field-display-value` does not
  exist.
- `create-form` and `create-form-submission` are `r/with-let` bindings. In the render body
  `create-form` makes a new empty form on every render, so every stored value is lost.
- A version before 0.9.1 skipped `false` as if it were nil. See
  [upgrading.md](../app/upgrading.md) if the app cannot upgrade.

## Check

- Submit without touching anything. The payload holds the initial and default values.
- Clear a field that has an initial value and submit. It stays empty on screen and in the
  payload.
- Untick a box that started ticked. The screen and the payload both give `false`.
