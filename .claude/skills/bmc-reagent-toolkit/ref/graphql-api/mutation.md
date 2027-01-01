# Send a GraphQL mutation and read its own result

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `form` = `bangmod.form.core`, `a` = `clojure.core.async`, `r` = `reagent.core`, `str` = `clojure.string`.
Uses: `required`, `text-field` and `submit-area` from [../form/basic-form.md](../form/basic-form.md), in the form only.

A create, rename or delete, with its result for the caller, and the same as a form submission.
This file is the home of the helpers `mutate!` and `mutation-error`. The API `:work` is declared in
[spec.md](spec.md).

```clojure
(defn mutate!
  "Sends a mutation. A promise of its result."
  [api mutation params]
  (js/Promise.
    (fn [resolve _]
      (a/take! (graphql-api/raw-execute api mutation {:params params}) resolve))))

(defn mutation-error
  "nil for a success, else a text."
  [{:keys [success? error]}]
  (when-not success?
    (if (= -1 (:status error))
      "No answer from the server. Check whether it was saved before you try again."
      (:message error))))

(defn rename-form [{:keys [id name on-saved]}]
  (r/with-let [f      (form/create-form :rename-project {:initial-values {:name name}})
               submit (form/create-form-submission f [_ {:keys [name]} dispatch]
                        (dispatch
                          (.then (mutate! :work :renameProject {:id id :name (str/trim name)})
                                 (fn [result]
                                   (when (:success? result) (on-saved))
                                   (mutation-error result)))))]
    [:form {:on-submit submit :no-validate true}
     [text-field f :name {:id (str "rename-" id) :label "Name" :validators [required]}]
     [submit-area f "Rename"]]))

(defn project-list []
  (r/with-let [projects (graphql-api/execute :work :projects)]
    [:ul
     (for [{:keys [id] :as project} (:data @projects)]
       ^{:key id}
       [:li [:span (:name project)]
        [rename-form (assoc project :on-saved #(graphql-api/execute projects))]])]))
```

Without a form, use the promise directly:

```clojure
(defn archive-button [id on-saved]
  (r/with-let [message (r/atom nil)
               archive! (fn [_]
                          (.then (mutate! :work :renameProject {:id id :name "Archive"})
                                 (fn [result]
                                   (when (:success? result) (on-saved))
                                   (reset! message (mutation-error result)))))]
    [:<>
     [:button {:type "button" :on-click archive!} "Rename to Archive"]
     (when @message [:p {:role "alert"} @message])]))
```

## The result

`(graphql-api/raw-execute api mutation {:params …})` returns a core.async channel. It delivers one
result, in the shapes of [query.md](query.md): `{:success? true :data {:id "1" :name "…"}}`, or
`{:success? false :error {:message "…" :errors […]}}`. `:data` is the value of the mutation, without
its name around it.

## Rules

- **Use `raw-execute` for the result of one action.** `execute` works for a mutation too and returns
  a handle to deref, but a handler needs the result as a value.
- **A failure is in `:error`**, not in `:data`. `:data` can stand beside it when the server answered
  in part. So test `:success?`, never `:data`.
- **A mutation updates no query.** After a success, execute the handle of each view that shows the
  data, as `:on-saved` does. Do nothing for data that a subscription pushes.
- **No answer is not a failure.** With the status -1 the server may have done the work. Say so in the
  text, as `mutation-error` does, and do not send the mutation again by yourself.
- An answer always comes, at the latest after the `:timeout` in the spec, which is 10 seconds if you
  leave it out. Give a slow mutation more, and write no timeout of your own.
- `dispatch` takes nil, a string or a promise of either. Pass it a promise that ends in
  `mutation-error`, never the channel or the result map: a map is not a valid result.
- Many servers report expected failures inside the data, as in
  `{:success? true :data {:success false :message "Taken"}}`. Look at the schema, ask for those
  fields in the spec and test them in `mutation-error` as well.
- Take from the channel once. It delivers one result and never closes.
- Call `raw-execute` outside an `a/go` block, as `mutate!` does. A name that is not declared throws
  `Query or mutation not found: … in API: work` at the call. Inside the promise that becomes a
  rejection, which a form shows. Inside `a/go` it reaches only the console.
- **The bindings of `with-let` do not run again.** Render the form with a key for its record, as
  `project-list` does, or it keeps the first `id`.
- An `:accessToken` in the spec is filled in by the library, see [auth.md](auth.md).
- The form side, with double submits and field errors, is in
  [../form/submission.md](../form/submission.md).

## Check

- An error from the server appears on the form, and the form stays filled.
- Stop the server and submit: an error appears, never success.
- Compile and test with the consuming project's own build.
