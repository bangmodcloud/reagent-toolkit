# reagent-http-api

Declare an API once, then choose how you want to use its results. Ordinary HTTP
requests use [cljs-ajax](https://github.com/JulianBirch/cljs-ajax). Live updates
use server-sent events (SSE) over `fetch`.

[Install `io.github.bangmodcloud/reagent-http-api`](../README.md#installation) ·
[Request options](#configure-an-endpoint) · [Live updates](#show-live-updates) ·
[Authentication](#auth) · [Reconnection](#reconnecting)

| When you need… | Call | What you get |
| --- | --- | --- |
| Data for a Reagent view | `(http/execute api endpoint opts)` | A reaction for HTTP or a subscription handle for SSE. Deref either in the view. |
| [One specific request's result](#use-one-requests-result) | `(http/raw-execute api endpoint opts)` | A core.async channel. Take one result from it. |
| [A stream outside a component](#manage-a-stream-outside-a-view) | `(http/subscribe api endpoint opts)` | The same handle as `execute` on an SSE endpoint. |
| [Shared state without starting any work](#read-shared-endpoint-state) | `(http/get-data-reaction api endpoint)` | A reaction for the whole endpoint. |

`opts` is optional. `raw-execute` throws on SSE endpoints and `subscribe` throws
on ordinary HTTP endpoints.

## Quick start

Suppose `GET /api/projects/42` returns `{"name":"Atlas"}`. Put the declaration
and view in the same namespace to start. Render `[project-page 42]` in your app.

```clojure
(ns example.projects
  (:require [bangmod.http-api.core :as http]
            [reagent.core :as r]))

(http/defapi :projects {:base-url "/api"}
  {:detail  {:method :get :uri "/projects/:id"}
   :rename  {:method :patch :uri "/projects/:id" :request-format :json}
   :changes {:method :sse :uri "/projects/:id/events"}})

(defn project-info [id]
  (r/with-let [opts {:path-params {:id id}}
               result (http/execute :projects :detail opts)]
    (let [{:keys [success? data error] :as response} @result]
      (cond
        (nil? response) [:p "Loading project…"]
        success?        [:h1 (:name data)]
        :else           [:div
                         [:p {:role "alert"}
                          (or (get-in error [:response :message])
                              "Could not load project.")]
                         [:button {:type "button"
                                   :on-click #(http/execute :projects :detail opts)}
                          "Retry"]]))
    (finally (http/unsubscribe! result))))

(defn project-page [id]
  ^{:key id} [project-info id])
```

You should see “Loading project…” followed by “Atlas” or an error with a retry
button. `r/with-let` runs the bindings once per mount. Calling `execute` in the
ordinary render body would send another request on every render.

If you move `defapi` into its own namespace, require that namespace at startup
so the declaration runs before the first call. A missing declaration causes
“Endpoint not found”. Hot reload updates named endpoints and leaves removed ones
registered until a full reload.

### What does the view see?

| Request state | Value of `@result` |
| --- | --- |
| Waiting for the first answer | `nil` |
| Success | `{:success? true :data {:name "Atlas"}}` |
| Initial failure | `{:success? false :error {:status 404 …}}` |
| A later refresh fails | `{:success? false :error … :data …}` with the last successful data visible to this reaction |

Check the response itself for loading. A successful `204` has `:data nil`.
The retry button can discard its return value because the original reaction
also sees later requests to `:projects :detail`. Its previous state stays
visible until the new answer arrives. Ordinary failures do not trigger automatic
retries. A [stale token](#auth) is the exception.

## Configure an endpoint

`(http/defapi api-name options endpoints)` registers a map of endpoint names
to specifications. `:base-url` in `options` is prepended directly to each
`:uri`, so put the joining slash on one side only. `:_options` is reserved.

| Endpoint key | Meaning |
| --- | --- |
| `:uri` | Path with optional placeholders such as `"/projects/:id"`. |
| `:method` | `:get` (default), `:post`, `:put`, `:patch`, `:delete` or `:sse`. |
| `:request-format` | `:json`, `:url`, `:transit` or `:raw`. Required for non-GET HTTP methods, including DELETE without parameters, unless the call supplies `:body`. |
| `:response-format` | `:json` (default, keywordizes keys), `:text`, `:transit` or `:raw`. |
| `:timeout` | Request timeout in milliseconds. Defaults to `10000`. |
| `:with-credentials` | Set to `true` to include cookies on cross-origin requests or streams. |

SSE uses GET and ignores both formats and the timeout. A GET and a stream can
share a URI if the server selects the response by the `Accept` header. Give
them separate endpoint names.

An empty `200` body fails JSON parsing. Return `204` for no content, or use
`:response-format :text` if the response is plain text.

### Pass options at call time

| Option | How it is used |
| --- | --- |
| `:path-params` | Substitutes percent-encoded values into the URI. `{:id "a/b"}` fills `:id` with `a%2Fb`. |
| `:params` | Query parameters on GET and SSE, or the value to encode for a request body. |
| `:headers` | Additional HTTP request headers. Streams use the [token injector](#auth) instead. |
| `:body` | A prebuilt HTTP body that takes precedence over `:params` and `:request-format`. |

### Upload a file

Pass a `js/FormData` as `:body`. Leave `Content-Type` unset so the browser can
supply the multipart boundary.

```clojure
(http/defapi :documents {:base-url "/api"}
  {:upload {:method :post :uri "/documents"}})

(defn upload! [file]
  (let [body (doto (js/FormData.) (.append "file" file))]
    (http/raw-execute :documents :upload {:body body})))
```

## Use one request's result

Use `raw-execute` for a command or whenever each caller needs its own answer.
Read the channel once with `a/take!` in a callback or `a/<!` inside a `go` block.
Only `raw-execute` returns a channel. Taking from `execute` throws.

```clojure
(ns example.commands
  (:require [bangmod.http-api.core :as http]
            [clojure.core.async :as a]
            [example.projects]))

(defn rename! [id new-name on-result]
  (a/take! (http/raw-execute :projects :rename
             {:path-params {:id id} :params {:name new-name}})
           on-result))
```

The callback receives `{:success? true :data body}` on success. **On failure,
the channel puts the error in `:data`**. For example, the following result has
an error message at `[:data :response :message]`.

```clojure
{:success? false
 :data {:status 409 :response {:message "That name is taken."}}}
```

Network errors may have no `:response`. For a form, return a promise that
resolves to `nil` on success or to a message with a fallback on failure.
See the [complete form submission example](form.md#send-the-form-to-a-server).

The rename request updates only the `:rename` endpoint. A live view can receive
the new name from `:changes` if the server publishes it. A view using only
`:detail` can request a refresh after the command succeeds.

## Switch projects or users

The library groups requests by **API name and endpoint name**. Path parameters,
query parameters and the current user are outside that key.

- A new HTTP `execute` reaction hides earlier answers, even when its first request
  fails. It follows that request **and later calls** to the same endpoint,
  including calls made with `raw-execute`.
- Only the latest request sent can update the shared result. If you request A
  and then B before A finishes, both reactions wait for B. A's answer is ignored
  by both, even if it arrives first. Each `raw-execute` channel still gets its own answer.
- Each SSE handle sees only its own stream. Two projects can use the same SSE
  endpoint side by side. For independent HTTP results, consume separate
  `raw-execute` channels and associate each result with its ID.

The `:key` on `[project-info id]` makes a new ID mount a fresh component. Include
the user in the key if the parent can survive a change of login, for example
`^{:key [user-id id]} [project-info id]`. A key restarts the component's work.
It doesn't separate simultaneous HTTP requests to the same endpoint.

## Show live updates

Use the `:changes` endpoint from the quick start. Add the following functions
to `example.projects` and render `[live-page 42]`.

```clojure
(defn project-live [id]
  (r/with-let [stream (http/execute :projects :changes {:path-params {:id id}})]
    (let [{:keys [data error connected? message-count]} @stream]
      (cond
        (= "unauthorized" error) [:p "Your session has ended."]
        (pos? message-count)     [:div
                                  [:h1 (:name data)]
                                  (when-not connected? [:p "Reconnecting…"])]
        error                    [:p {:role "alert"} "Could not connect. " error]
        :else                    [:p "Waiting for the first update…"]))
    (finally (http/unsubscribe! stream))))

(defn live-page [id]
  ^{:key id} [project-live id])
```

A subscription always dereferences to a map. This is its initial state.

```clojure
{:sse? true :connected? false :message-count 0
 :data nil :last-message nil :error nil}
```

- `:connected?` becomes true when the server accepts the connection, possibly
  before any data arrives.
- `:data` holds the latest delivered message. `:last-message` is its older alias.
  The client parses JSON with keyword keys and keeps unparseable input as text.
- `:message-count` increments even for identical frames. It starts at zero for
  each subscription and survives reconnects. Use it to distinguish waiting from
  a valid `false` or `null` payload.
- `:error` is a string on failure. The last data stays available, so check
  `"unauthorized"` before showing it. A session that has ended won't reconnect.

Call `unsubscribe!` with the handle on unmount. This aborts the connection and
cancels pending reconnects. It leaves the handle's last state intact. Calling
it again, passing `nil` or passing an HTTP reaction is safe. It does not cancel
an ordinary request.

**React Suspense and error boundaries.** `r/with-let` opens the stream during
render. If React abandons that render before mount, the cleanup may never run.
Keep the stream owner mounted and put a boundary around children that may
suspend or throw.

### What the server sends

Return `200` with `Content-Type: text/event-stream`. Here is one event for
the project view. End each event with a blank line.

```text
id: 17
event: changed
data: {"name":"Atlas"}

```

Each delivered event replaces `:data`. For a view that renders the latest frame
directly, send a complete snapshot on each update. For example, a list view
needs the whole list. If your server sends only changes, the client must apply
those changes to an existing model.

### Stream options and callbacks

Both `execute` on SSE and `subscribe` accept `:path-params` and `:params` plus
these options. Read the handle for rendering. Use callbacks for side effects.

| Option | When it applies |
| --- | --- |
| `:events` | Named events to deliver. Defaults to `["changed"]`. A custom list replaces the default. Unnamed events and `"message"` always arrive. `"reconnect"` is reserved. |
| `:on-open` | `(fn [])` runs on every successful connection, before its first frame. |
| `:on-message` | `(fn [data])` receives the parsed value after the handle updates. |
| `:on-error` | `(fn [message])` receives `"HTTP <status>"`, `"connection lost"` or `"unauthorized"` after the error is recorded. |

Unlisted event names update neither `:data` nor `:message-count`. Exceptions
in callbacks surface in the console while the stream continues.

### Manage a stream outside a view

A stream shared by signed-in views can live in their common parent. Pass the
value down and let the parent close the stream on logout. If the stream has no
component owner, keep its handle so you can close it explicitly.

```clojure
(defonce active-stream (atom nil))

(defn stop! []
  (http/unsubscribe! @active-stream)
  (reset! active-stream nil))

(defn watch-project! [id]
  (stop!)
  (reset! active-stream
          (http/subscribe :projects :changes
            {:path-params {:id id}
             :on-error (fn [message] (js/console.warn message))})))
```

Call `stop!` when the session ends. Calling `watch-project!` again closes the
previous subscription before opening another.

## Read shared endpoint state

`@(http/get-data-reaction :projects :detail)` reads the endpoint's shared
value without starting a request. The endpoint must already be declared.
Optionally call `(http/init)` once at startup to mirror all shared values into
re-frame app-db under `[:_http-api :data api-name endpoint-name]`.

| Endpoint | What shared readers see |
| --- | --- |
| HTTP | The last accepted result, initially `nil`. It stays visible while a new request runs. A failed refresh retains the last successful `:data` alongside `:error`. |
| SSE | The most recently opened subscription that is still active, even while it waits for its first frame. When it closes, the previous active stream becomes visible, or `nil` if none remain. |

**Shared HTTP state can still contain another project's or user's data.** Use a
fresh `execute` reaction for a newly mounted screen. For streams, pass each
handle's value to its consumers. If mounting the stream owner depends on the
shared value being empty, opening and closing can trigger a loop.

## Auth

Register the hooks once at app startup. This example takes the app's token atom,
refresh function and sign-in redirect as arguments.

```clojure
(defn configure-auth! [token refresh! go-to-login!]
  (http/set-auth-token-provider! (fn [] @token))
  (http/set-token-stale-handler! refresh!)
  (http/set-unauthorized-handler!
    (fn [_result]
      (reset! token nil)
      (go-to-login!))))
```

The provider returns a token or `nil`. The client reads it on each request attempt
and on every stream connection. The default injector adds
`Authorization: Bearer <token>`. An explicit HTTP `:headers {:authorization …}`
takes precedence. For cross-origin streams, allow `Authorization` and, when using
event IDs, `Last-Event-ID` in the server's CORS configuration.

To use another header, install an injector. It receives the finished request map
and the token when one is available, for both HTTP and SSE. Pass `nil` to
`set-auth-token-injector!` to restore the default.

```clojure
(http/set-auth-token-injector!
  (fn [request token] (assoc-in request [:headers :x-api-key] token)))
```

### Handle a 401

| Server response | HTTP request | SSE connection |
| --- | --- | --- |
| `401` with parsed body `{"reason":"token-stale"}` | With a stale handler, wait for refresh and retry once. Deliver the retry result. | Refresh and reopen. Repeated stale responses can trigger further attempts. |
| Any other `401` | Call the unauthorized handler if installed and still deliver the failure. | End the stream, remove it from shared state, report `"unauthorized"` and call the unauthorized handler once if installed. |

- `refresh!` takes no arguments. Update the token before its core.async channel
  delivers a value or closes. Concurrent stale calls share this refresh. Complete
  the channel even on failure. A promise counts as immediate completion.
- Avoid throwing in the handler or refreshing through a request that can itself
  receive `token-stale`. Either can leave all waiting calls blocked.
- Without a stale handler, HTTP delivers the original stale failure. SSE keeps
  reopening with the available token without reporting an error. A second stale
  HTTP response after a retry goes to the caller and skips the unauthorized handler.
- HTTP checks `[:data :response :reason]` in the channel result. With `:text` or
  `:raw`, the same JSON body remains text and a 401 counts as an ended session.
- The unauthorized handler takes one failed result, including for a failed login.
  Make the redirect safe if the user is already on the login page.

## Reconnecting

The client reconnects automatically. A successful open resets the delay. After
a failure, the delay starts at one second and doubles up to 30 seconds. The
server's latest valid `retry:` value in milliseconds sets a minimum delay, which
can exceed 30 seconds.

| Event | Client behavior |
| --- | --- |
| `200` with `text/event-stream` | Mark connected, clear the error and call `:on-open`. |
| `401` | Follow the [authentication rules](#handle-a-401). |
| Other status or wrong content type | Report `"HTTP <status>"` and retry with backoff. |
| Network loss or unexpected end of stream | Report `"connection lost"` and retry with backoff. |
| `event: reconnect` with a data frame | Reopen with backoff. If the data is `{"reason":"token-stale"}`, refresh first. |

A `reconnect` control event and a stale-token 401 leave the handle state unchanged
and skip `:on-error`. The server decides how to cover updates missed during a gap.

- **Snapshots.** Send the latest state as the first frame of every connection.
  Start listening for changes before reading that state to avoid missing an update.
- **Replay.** Give events IDs and replay missed updates on reconnect. The client
  sends the last nonempty ID in `Last-Event-ID`. An empty `id:` clears it.

### Test the server contract without a browser

These functions run under Node without loading the HTTP transport. Pass the
channel result from `raw-execute` to the 401 predicates.

| Namespace | Function | Result |
| --- | --- | --- |
| `bangmod.http-api.retry` | `(token-stale-401? result)` | Whether the failed request qualifies for a token refresh. |
| `bangmod.http-api.retry` | `(session-over-401? result)` | Whether the failure is any other 401. |
| `bangmod.http-api.retry` | `(reload-before-reopen? reason)` | True for `"token-stale"`, also available as `stale-token-reason`. |
| `bangmod.http-api.sse` | `(stream-url base-url uri path-params params)` | The path and query joined to the base URL. |
| `bangmod.http-api.sse` | `(response-action status content-type reason)` | `:open`, `:reload-token`, `:session-over` or `:backoff`. |
