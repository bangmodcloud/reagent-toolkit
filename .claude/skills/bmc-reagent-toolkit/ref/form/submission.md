# Submit a form or run a command from a button

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `http` = `bangmod.http-api.core`, `router` = `bangmod.router.core`, `r` = `reagent.core`, `str` = `clojure.string`.
Uses: `request` and `outcome` from [commands.md](../http-api/commands.md), `required`, `text-field` and `submit-area` from [basic-form.md](basic-form.md).

Build the `:on-submit` handler with `form/create-form-submission` and report the result through
`dispatch`. Read it for every form or button that sends a write to the server.

## Example

```clojure
(http/defapi :projects {:base-url "/api"}
  {:create {:method :post   :uri "/projects"     :request-format :json}
   :rename {:method :patch  :uri "/projects/:id" :request-format :json}
   :remove {:method :delete :uri "/projects/:id" :request-format :json}})

(defn rename-form [{:keys [id name]}]
  (r/with-let [f       (form/create-form :rename-project {:initial-values {:name name}})
               rename! (form/create-form-submission f [_ {:keys [name]} dispatch]
                         (dispatch (.then (request :projects :rename
                                                   {:path-params {:id id}
                                                    :params {:name (str/trim name)}})
                                          outcome)))]
    [:form {:on-submit rename! :no-validate true}
     [text-field f :name {:id "rename-name" :label "Name" :validators [required]}]
     [submit-area f "Rename"]]))
```

- `(request api ep opts)` sends one request with `http/raw-execute`. It returns a promise of
  `{:success? true :data body}` or `{:success? false :data error-map}`. A failed request
  resolves too. Pass `{}` when there are no options.
- `(outcome result)` returns what `dispatch` takes: nil for a success, else the string at
  `[:data :response :message]`, else `"Request failed."`. Adapt that path to the server's error
  bodies.
- For a GraphQL mutation use the helpers in [mutation.md](../graphql-api/mutation.md) instead.

## The `dispatch` contract

`(form/create-form-submission f [form values dispatch] body…)` is a macro. The vector names the
form, the map of values and the `dispatch` function: exactly three names. Each may destructure,
and `_` skips one. On submit the handler prevents the browser default, then touches and validates
every registered field. It stops if a field has an error or a submission is in flight. Otherwise
it runs the body once.

| Passed to `dispatch` | Result |
| --- | --- |
| nil | Success. Clears the form error. |
| A string | Failure. `form-api/get-form-display-error` returns it. |
| A promise of either | Submitting until it settles. The handler returns the chained promise. |
| Anything else, a second call, no call, an exception, a rejection | The form is marked failed with the error's message **and** the error is thrown or rejected. |

- **Call `dispatch` exactly once, on every branch, before the body returns.** A call from a later
  callback, such as a `.then`, a channel take or `js/setTimeout`, counts as no call. By then the
  handler has thrown, and the form error reads
  `create-form-submission: dispatch was never called — the submission is unhandled`.
- **For async work give `dispatch` the promise**, as above. It does not take a core.async channel,
  so turn the channel into a promise, as `request` does.
- `dispatch` takes only nil, a string or a promise of either. A response map, a boolean, a
  channel or a result vector such as `[:success]` throws `dispatch expects`. A promise must
  resolve to nil or a string too, so the last `.then` returns what `outcome` returns, not the
  response.
- **nil is success, also when a promise resolves to it.** So
  `(dispatch (get-in data [:response :message]))` reports a failed request as success whenever
  the message is missing: a timeout, a network error, a body that is not JSON, or
  `"message": null`. Always end with a fallback string. `outcome` does.
- Return expected failures as strings. A server error can only be shown on the form, not on a
  single field.
- A second submit while one is in flight does not run the body. The disabled button only shows it.
- `values` holds each registered field's stored value. A field that was never touched gets its
  initial value, else its default. Keys that are only in `:initial-values` are missing, so `id`
  comes from the arguments.
- A write endpoint needs `:request-format`, **even a DELETE with no body**. Without it the call
  throws, the promise rejects and the form shows `unrecognized request format`.
- With the default `:response-format :json`, an empty 200, 201 or 202 answer is a failure
  although the server did the work. Answer 204, or declare `:response-format :text`.
- **`create-form` and `create-form-submission` are `r/with-let` bindings.** In the render body
  `create-form` makes a new empty form on every render, so typing does nothing, and
  `create-form-submission` builds a new handler on every render.
- The bindings do not run again when arguments change, so the body keeps the first `id`. Render
  the owner with a key: `^{:key id} [rename-form project]`.
- A successful submit keeps the values. To clear them, call `(form-api/reset-form f)` in the
  `.then`, only on success, and still return the outcome:
  `(fn [result] (or (outcome result) (form-api/reset-form f)))`. It needs 0.11.0 or
  later. Before 0.11.0, change the `:key`. With a plain map as `:initial-values` the reset shows
  the values from before the save. See [reset.md](reset.md).

## Use the response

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

- `:projects/detail` must be a registered route. `router/url-for` returns `""` for an unknown
  handler, and `router/navigate!` takes one argument.
- To refresh an HTTP read instead, call `http/execute` on that read's endpoint again in the
  `when`. A reaction that an earlier `http/execute` returned follows every later request to its
  endpoint, so the mounted view updates.

## Command button

A form without fields gives a button the same error and in-flight handling. Each button needs a
form ID of its own, because reusing an ID replaces the registry entry.

```clojure
(defn remove-button [id]
  (r/with-let [f       (form/create-form (str "remove-" id))
               remove! (form/create-form-submission f [_ _ dispatch]
                         (dispatch (.then (request :projects :remove {:path-params {:id id}})
                                          outcome)))]
    [:form {:on-submit remove!}
     [submit-area f "Delete"]]))
```

## Lower-level handlers

Prefer the macro. `(form-api/handle-submit f (fn [values] result))` builds a handler whose function
returns `(form/create-success-submission-result)`,
`(form/create-failed-submission-result message)` or a core.async channel of either.
`(form-api/start-submission f)` runs the same checks and returns the values or nil. After a map,
finish with `(form-api/handle-form-submission-result f result)`, or the form stays submitting.
**Never pass these results to `dispatch`.** It throws `dispatch expects`. The lower-level handlers
do not throw. They set the form error: `Form submission error with no error message !!` for a
failed result without a message, and `Wrong result from form submission: <result>` for any other
return value. nil and strings belong to `dispatch`, not here. Details are in [api.md](api.md).

## Check

- A failed submit shows the message and the form stays filled.
- A double submit sends one request.
- A request that fails without a message, such as a timeout, shows the fallback text.
- The handler accepts nil for the event. When the body dispatched a promise it returns the
  chained promise, so a Node test can call it and wait. See [testing.md](../app/testing.md).
