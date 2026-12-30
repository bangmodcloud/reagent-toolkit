# Send a token and handle 401

Aliases: `http` = `bangmod.http-api.core`, `a` = `clojure.core.async`.

The four auth hooks, each set once at startup before the first request, and what a 401 does to an
HTTP request and to an SSE stream. The complete login, logout and refresh flow is in
[../app/session.md](../app/session.md).

```clojure
(http/defapi :session {:base-url "/api"}
  {:refresh {:method :post :uri "/refresh" :request-format :json :with-credentials true}})

(defonce token (atom nil))

(defn refresh-token!
  "The stale handler. Its channel delivers when the refresh is over, failed or not."
  []
  (a/go
    (let [{:keys [success? data]} (a/<! (http/raw-execute :session :refresh))]
      (when (and success? (:token data))
        (reset! token (:token data))))
    true))

(defn init-auth!
  "Call once at startup. go-to-login! takes no arguments."
  [go-to-login!]
  (http/set-auth-token-provider! (fn [] @token))
  (http/set-token-stale-handler! refresh-token!)
  (http/set-unauthorized-handler!
    (fn [_result]
      (reset! token nil)
      (go-to-login!))))

(defn send-token-as-api-key!
  "Optional. Replaces the default Authorization header."
  []
  (http/set-auth-token-injector!
    (fn [request api-key] (assoc-in request [:headers :x-api-key] api-key))))
```

The example assumes that the server keeps the session in a cookie and answers the refresh with
`{"token": "…"}`. Adapt both.

| Hook | Contract |
| --- | --- |
| `(http/set-auth-token-provider! (fn [] token))` | Read on every request, retry and stream open. Return nil when there is no token, and nothing is added. An empty string is sent as a token. |
| `(http/set-auth-token-injector! (fn [request token] request))` | Called only when the provider returned a token. The default adds `Authorization: Bearer <token>`, unless the call's own `:headers` has the keyword key `:authorization`, which wins. Used for HTTP and SSE. Nil restores the default. |
| `(http/set-token-stale-handler! (fn [] channel))` | Refreshes the token. Store the new token before the channel delivers or closes. |
| `(http/set-unauthorized-handler! (fn [result] …))` | The session is over. `result` is `{:success? false :data {:status 401 …}}`. |

| Response | HTTP | SSE |
| --- | --- | --- |
| 401 whose JSON body has `"reason": "token-stale"` | Waits for the stale handler, resends once, and delivers that answer. Without a handler the failure is delivered. | Refreshes and reopens. Without a handler it keeps reopening with the refused token and reports no error. |
| Any other 401, **a rejected login included** | Calls the unauthorized handler, then delivers the failure as usual. | Ends the stream with `:error "unauthorized"` and calls the handler once. It does not reopen. |

## Rules

- The stale handler must return a core.async channel that delivers or closes **even when the
  refresh fails**, and must not throw. Otherwise every request that waits for the refresh hangs,
  and so does every later stale request. A promise counts as already complete, so the request is
  resent before the refresh has finished. Store the new token before the channel delivers or
  closes, as `refresh-token!` does.
- **Set a stale handler if the server answers `token-stale`.** Without one a request gets that 401
  as its failure, and a stream keeps reopening with the refused token and reports no error.
- Concurrent stale callers share one refresh.
- The refresh request carries the stale token too. If its endpoint answered `token-stale`, every
  waiting caller would hang, so the server must ignore that header there.
- A second `token-stale` after the retry goes to the caller, not to the unauthorized handler.
- HTTP reads the reason from the parsed body, at `[:data :response :reason]` of the channel
  result. With `:response-format :text` or `:raw` the body is not parsed, so every 401 ends the
  session.
- The unauthorized handler also runs for a rejected login. Make it safe to run when the person is
  already on the login page.
- The unauthorized handler must not throw. For an HTTP request the result would never be
  delivered, so a waiting view stays on loading.
- Without an unauthorized handler nothing extra happens. The request's failure is delivered, and
  the stream ends with `"unauthorized"`.
- Keep the token in a plain `atom`, not a Reagent atom. The provider runs inside `execute` during
  render, so a Reagent atom would re-render views when the token changes.
- The provider is read again for every attempt. The retry after a refresh and a reopened stream
  carry the new token without more code.
- The provider returns nil when there is no token, and then nothing is added. An empty string is
  sent as a token.
- An open stream keeps the identity it connected with. After a change of user, remount its owner
  with a key that holds the user, or close and reopen it.
- A query parameter instead of a header works for GET and SSE only, with
  `(assoc-in request [:params :api_key] token)`. On other methods `:params` is the body.
- The injector gets the finished request map. For HTTP that is `:uri`, `:method`, `:timeout` and
  `:response-format`, plus `:params`, `:format`, `:body`, `:headers` and `:with-credentials` when
  set. For a stream it is `:uri`, `:method` and `:headers`, plus `:params` and `:with-credentials`.
- Cross-origin, CORS must allow the `Authorization` header, and `Last-Event-ID` for streams.
- Set the hooks before the app renders. A view that mounts earlier sends its request without a
  token. The startup order is in [../app/startup.md](../app/startup.md).

## Check a result in a test

These pure functions run under Node. `result` is what `raw-execute` delivers.

| Call | Result |
| --- | --- |
| `(bangmod.http-api.retry/token-stale-401? result)` | Does this failure trigger a token refresh? |
| `(bangmod.http-api.retry/session-over-401? result)` | Is it any other 401? |
| `(bangmod.http-api.auth/bearer-injector request token)` | The request with the default header added. |
