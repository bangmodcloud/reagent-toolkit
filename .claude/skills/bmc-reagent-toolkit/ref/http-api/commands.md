# Send a command and read its own result

Aliases: `http` = `bangmod.http-api.core`, `a` = `clojure.core.async`, `str` = `clojure.string`.

Use `http/raw-execute` for a command such as create, rename or delete, for a form submission, and
whenever each caller needs its own answer: it sends one request and delivers that request's own
result on a channel. This file is the home of the helpers `request` and `outcome`.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail {:method :get    :uri "/projects/:id"}
   :rename {:method :patch  :uri "/projects/:id" :request-format :json}
   :remove {:method :delete :uri "/projects/:id" :request-format :json}})

(defn request
  "Sends one request. A promise of {:success? true :data body}
   or {:success? false :data error-map}."
  [api ep opts]
  (js/Promise.
    (fn [resolve _]
      (a/take! (http/raw-execute api ep opts) resolve))))

(defn outcome
  "What a submission dispatches for a result: nil, or an error message. Anything but a string
   is replaced, because dispatch accepts no other type."
  [{:keys [success? data]}]
  (when-not success?
    (let [message (get-in data [:response :message])]
      (if (and (string? message) (not (str/blank? message)))
        message
        "Request failed."))))

(defn rename!
  "A promise of nil, or of an error message. A success refreshes the views of :detail."
  [id new-name]
  (.then (request :projects :rename {:path-params {:id id} :params {:name new-name}})
         (fn [result]
           (when (:success? result)
             (http/execute :projects :detail {:path-params {:id id}}))
           (outcome result))))

(defn remove!
  "The same with core.async. Calls on-done with nil, or with an error message."
  [id on-done]
  (a/go
    (let [result (a/<! (http/raw-execute :projects :remove {:path-params {:id id}}))]
      (on-done (outcome result)))))
```

`outcome` assumes error bodies like `{"message": "…"}`. Adapt `[:response :message]` to the server.
`request` takes all three arguments, so pass `{}` when there are no options. In a form, give the
promise to the submission: `(dispatch (.then (request …) outcome))`. The form side is in
[../form/submission.md](../form/submission.md).

## The result

`(http/raw-execute api ep opts)` returns a core.async channel. `opts` is optional and takes
`:path-params`, `:params`, `:headers` and `:body`, see [endpoints.md](endpoints.md). The channel
delivers `{:success? true :data body}` or `{:success? false :data error-map}`.

| Failure | `error-map` |
| --- | --- |
| Error status with a parsed body | `{:status 409 :status-text "Conflict" :failure :error :response {:message "…"}}` |
| Error status, body not JSON | `{:status 500 :status-text "…" :failure :error :response nil :parse-error {…}}` |
| **Success status, body empty or not JSON** | `{:status 200 :status-text "…" :failure :parse :response nil :original-text ""}` |
| Timeout | `{:status -1 :status-text "Request timed out." :failure :timeout}` |
| Network error | `{:status 0 :status-text "Request failed." :failure :failed}` |

## Rules

- **On a channel result the failure is in `:data`.** `:error` exists only on what `execute`
  returns. Code that reads `:error` here gets nil and reports the failure without a message.
- **Every endpoint whose method is not GET needs `:request-format`**, even a DELETE with no body,
  unless the call passes `:body`. Without it the call throws
  `["unrecognized request format: " nil]`.
- **A `:json` write without `:params` still sends a body, the text `null`.** Pass `:params {}` if
  the server wants an object. For a command that must send an empty body, such as
  `POST /projects/7/archive`, declare the endpoint with `:request-format :raw` and pass no
  `:params`. That sends nothing, as `text/plain`.
- Always give a message fallback, as `outcome` does. `:response` is nil or absent for a network
  error, a timeout and a body that does not parse.
- With `:response-format :json`, the default, an empty 200, 201 or 202 is a failure even though
  the server did the work. Only 204 and 205 may be empty, and they give `:data nil`. Have the
  server answer 204, or set `:response-format :text` on the endpoint.
- Success statuses are 200, 201, 202, 204, 205, 206 and 304. Every other status is a failure.
- Take from the channel once, with `a/take!` or with `a/<!` inside `a/go`. It delivers one result
  and never closes, so a second take waits forever.
- Only `raw-execute` returns a channel. Taking from what `execute` returns throws
  `No protocol method ReadPort.take! defined for type reagent.ratom/Reaction`.
- `raw-execute` throws on an `:sse` endpoint. Open a stream with `execute` or `subscribe`.
- A throw inside `request`, such as `Endpoint not found: rename in API: projects`, becomes a
  rejected promise. A form submission then fails with that message.
- A command updates only its own endpoint. Views of another endpoint do not change. If a stream
  publishes the change, do nothing. Otherwise call `execute` on the read again after a success, as
  `rename!` does, and discard what it returns. Every mounted reaction of that endpoint updates.
- A `raw-execute` is also a request to its endpoint: reactions that `execute` returned for the same
  `[api ep]` follow its answer. Give a command, or a second use of one URL, an endpoint name of its
  own unless that refresh is wanted.
- The channel always gets its own request's answer, also when a later request to the endpoint was
  sent before the answer arrived.
- Nothing is retried, with one exception. When a stale handler is set, a 401 whose body has
  `"reason": "token-stale"` makes the request go out once more, and the channel gets that answer.
  Every other 401 also calls the unauthorized handler. See [auth.md](auth.md).
- A sent request cannot be cancelled.
