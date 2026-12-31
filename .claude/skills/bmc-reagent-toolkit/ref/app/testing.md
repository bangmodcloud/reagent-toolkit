# Test under Node

Aliases: `form` = `bangmod.form.core`, `form-api` = `bangmod.form.api`, `str` = `clojure.string`.

What a `:node-test` build needs before these libraries load, how to test form logic without a
DOM, and the pure http-api functions that pin the server contract. Route tests are in
[testing.md](../router/testing.md) of the router.

The code blocks below sit in a test namespace with this `ns` form. It adds the test macros and two
http-api namespaces to the aliases above.

```text
(ns app.project-test
  (:require [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [bangmod.http-api.retry :as retry]
            [bangmod.http-api.sse :as sse]
            [cljs.test :refer [async deftest is]]
            [clojure.string :as str]))
```

## The build

Use the project's own test build and command. If it has none, add a build to `shadow-cljs.edn`,
then run `npx shadow-cljs compile test` and `node target/node-tests.js`.

```edn
{:builds {:test {:target    :node-test
                 :output-to "target/node-tests.js"
                 :ns-regexp "-test$"}}}
```

| A test namespace requires | npm package it needs | Without it `node` stops with |
| --- | --- | --- |
| `bangmod.form.core`, `bangmod.router.core`, `bangmod.datatable.core`, `bangmod.graphql-api.core`, or anything else that loads Reagent | `react` | `Cannot find module 'react'` |
| `bangmod.http-api.core`, directly or through a view | `react` and `xmlhttprequest` | `Cannot find module 'xmlhttprequest'` |
| Only `bangmod.http-api.sse` and `bangmod.http-api.retry` | Nothing | |

- The app has `react` already. A test that loads `bangmod.http-api.core`, directly or through a
  view, also needs `xmlhttprequest`, or `node` stops with `Cannot find module 'xmlhttprequest'`.
  Add it with `npm install --save-dev xmlhttprequest`.
- **One namespace that fails to load stops the whole run.** No test runs, not even those of the
  other namespaces. The compile itself succeeds, and the error shows only when `node` starts.
- `xmlhttprequest` only lets the namespace load. A request that a Node test really sends still
  throws `XMLHttpRequest is not defined`. Give the code under test a send function instead, as
  below.
- `router/start!`, `router/navigate!` and anything that reads `js/window` need a browser. Keep
  them out of the functions a Node test calls, or pass them in as arguments.
- The build runs the namespaces that match `:ns-regexp`. A namespace with another name is
  skipped without a message.

## Form logic

A form needs no DOM. Register the fields as the view does and call the handler with nil for the
event. Pass the send function in as an argument so that a test can replace it. `required` and
`rename-handler` stand for the app's own code.

```clojure
(defn required [value]
  (when (str/blank? (str value)) "This field is required."))

(defn rename-handler [f send!]
  (form/create-form-submission f [_ {:keys [name]} dispatch]
    (dispatch (send! (str/trim name)))))

(deftest rename-submission
  (async done
    (let [f      (form/create-form :rename-test {:initial-values {:name " Atlas "}})
          sent   (atom [])
          submit (rename-handler f (fn [name]
                                     (swap! sent conj name)
                                     (js/Promise.resolve "Name is taken.")))]
      (form-api/register-field f :name {:validators [required]})
      (form-api/change-field-value f :name "")
      (submit nil)
      (is (= [] @sent) "an invalid form does not send")
      (is (= "This field is required." (form-api/get-field-display-error f :name)))
      (form-api/change-field-value f :name " Atlas 2 ")
      (.then (submit nil)
             (fn []
               (is (= ["Atlas 2"] @sent))
               (is (= "Name is taken." (form-api/get-form-display-error f)))
               (done))))))
```

- Register every field that the view registers. Registration brings the validators, and only a
  registered field submits its initial or default value. Without it the body gets nil for the
  field and no validator runs.
- `(submit nil)` returns a promise only when the body gave `dispatch` a promise. It returns nil
  when the form was invalid, and when the body dispatched nil or a string. Read the form right
  after the call in those cases. `.then` on nil throws.
- The getters work outside a component. They return plain values, as in the example.

## The server contract

These functions need neither React nor `xmlhttprequest`. Use them to pin the server's contract and
treat every other internal namespace as private. `result` is what `raw-execute` delivers.

| Function | Returns |
| --- | --- |
| `(sse/stream-url base-url uri path-params params)` | The URL a stream opens: `base-url`, then `uri` with its placeholders filled, then `params` as a query string. Values are percent-encoded. The function adds no token. |
| `(sse/response-action status content-type reason)` | What a stream does with its HTTP response. `:open` for 200 with the content type `text/event-stream`, `:reload-token` for a 401 whose reason is `"token-stale"`, `:session-over` for any other 401, `:backoff` for the rest, also for a nil status, which is a network error. |
| `(retry/token-stale-401? result)` | `true` if the failure triggers a token refresh: status 401 and `"token-stale"` at `[:data :response :reason]`. |
| `(retry/session-over-401? result)` | `true` for any other failed 401. That one calls the unauthorized handler. |
| `(retry/reload-before-reopen? reason)` | `true` only for `"token-stale"`, as the reason of a stream's `reconnect` event. |

```clojure
(deftest server-contract
  (let [stale    {:success? false :data {:status 401 :response {:reason "token-stale"}}}
        rejected {:success? false :data {:status 401 :response {:message "Wrong password."}}}]
    (is (retry/token-stale-401? stale))
    (is (not (retry/session-over-401? stale)))
    (is (retry/session-over-401? rejected))
    (is (retry/reload-before-reopen? "token-stale"))
    (is (not (retry/reload-before-reopen? "token-expired"))))
  (is (= "/api/projects/42/events?tab=logs"
         (sse/stream-url "/api" "/projects/:id/events" {:id 42} {:tab "logs"})))
  (is (= :open (sse/response-action 200 "text/event-stream; charset=utf-8" nil)))
  (is (= :reload-token (sse/response-action 401 "application/json" "token-stale")))
  (is (= :session-over (sse/response-action 401 "application/json" nil)))
  (is (= :backoff (sse/response-action 503 "text/html" nil)))
  (is (= :backoff (sse/response-action nil nil nil))))
```

## Check

- Compile and test with the consuming project's own build.
- The run prints `Testing <namespace>` for every namespace it ran. A new namespace that is not
  listed was skipped.
