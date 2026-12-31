# Send a GraphQL mutation and read its own result

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `a` = `clojure.core.async`, `r` = `reagent.core`, `str` = `clojure.string`.
Uses: `required`, `text-field` and `submit-area` from [../form/basic-form.md](../form/basic-form.md), in the form only.

A create, rename or delete, with its result for the caller, and the same as a form submission.
This file is the home of the helpers `mutate!` and `mutation-error`. The API `:work` is declared in
[spec.md](spec.md).

```clojure
(defn mutation-error
  "nil for a success, else a text. `answer` is nil when none came in time."
  [{:keys [errors] :as answer}]
  (cond
    (nil? answer) "No answer from the server. Check whether it was saved before you try again."
    errors        (or (:message (first errors)) "Could not save.")))

(defn mutate!
  "Sends a mutation. A promise of its answer, or of nil after 15 seconds."
  [api mutation variables]
  (js/Promise.
    (fn [resolve _]
      (let [answer (graphql-api/graphql-mutate api mutation variables)]
        (a/go (resolve (first (a/alts! [answer (a/timeout 15000)]))))))))

(defn rename!
  "A promise of nil, or of an error text. A success refreshes every view of :projects."
  [id new-name]
  (.then (mutate! :work :renameProject {:id id :name new-name})
         (fn [answer]
           (or (mutation-error answer)
               (do (graphql-api/graphql-query :work :projects)
                   nil)))))

(defn rename-form [{:keys [id name]}]
  (r/with-let [f      (form/create-form :rename-project {:initial-values {:name name}})
               submit (form/create-form-submission f [_ {:keys [name]} dispatch]
                        (dispatch (rename! id (str/trim name))))]
    [:form {:on-submit submit :no-validate true}
     [text-field f :name {:id "rename-name" :label "Name" :validators [required]}]
     [submit-area f "Rename"]]))
```

Without a form, use the promise directly:

```clojure
(defn rename-button [id]
  (r/with-let [message (r/atom nil)]
    [:<>
     [:button {:type     "button"
               :on-click (fn [_] (.then (rename! id "Archive") #(reset! message %)))}
      "Rename to Archive"]
     (when @message [:p {:role "alert"} @message])]))
```

## The result

`(graphql-api/graphql-mutate api mutation variables)` returns a core.async channel. It delivers
one answer, in the shapes of [query.md](query.md): `{:data {:renameProject {…}}}`, or `:errors`
with or without `:data`.

## Rules

- **Read the result from the channel, not from the slot.** `get-data-reaction` with `:mutation`
  gives the last answer of anybody's call. It still holds the answer of the previous attempt while
  the next one runs, so a view that tests it shows an old error or an old success. A `:query-id`
  gives the call a slot of its own, but that keeps the last answer too, until `clear-cache!`.
- **Never wait without a timeout.** Over a websocket the answer is lost when the connection drops,
  and the channel never delivers. Over HTTP there is no time limit unless `:impl` has a `:timeout`.
- **No answer is not a failure.** The server may have done the work. Say so in the text, as
  `mutation-error` does, and do not send the mutation again by yourself.
- **Test for nil before `:errors`.** `(:errors nil)` is nil, so code that only tests `:errors`
  reports a timeout as a success. In a form `dispatch` takes nil as success too.
- `dispatch` takes nil, a string or a promise of either. Pass it `(rename! …)`, never the channel
  or the answer map.
- `:errors` decides, not `:data`. A failed mutation often comes as
  `{:data {:renameProject nil} :errors […]}`.
- Many servers report expected failures inside the data, as in
  `{:data {:renameProject {:success false :message "Taken"}}}`. Then `:errors` is absent. Look at
  the schema, ask for those fields in the spec and test them in `mutation-error` as well.
- **A mutation updates no query and no subscription.** After a success, call `graphql-query` again
  for each query that shows the data, as `rename!` does. Do nothing for data that a subscription
  pushes.
- Call `graphql-mutate` outside the `a/go` block, as `mutate!` does. A name that is not declared
  throws `Mutation not found: … in API: work` at the call. Inside the promise that becomes a
  rejection, which a form shows. Inside `a/go` it would reach only the console, and the promise
  would never settle.
- **The bindings of `with-let` do not run again.** Render the form with a key for its record,
  `^{:key id} [rename-form project]`, or it keeps the first `id`.
- Take from the channel once. It delivers one answer and never closes.
- An `:accessToken` variable is not added by itself. Pass it like the others, see
  [auth.md](auth.md).
- The form side, with double submits and field errors, is in
  [../form/submission.md](../form/submission.md).

## Check

- An error from the server appears on the form, and the form stays filled.
- Stop the server and submit: the text for "no answer" or a failed request appears, never success.
- Compile and test with the consuming project's own build.
