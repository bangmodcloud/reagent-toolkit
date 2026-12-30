# Show live updates from a stream

Aliases: `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

A view that opens a server-sent events (SSE) stream, renders its latest frame and closes the
stream when it unmounts. Also covers a stream that only signals a change and a stream with no
component owner.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:detail  {:method :get :uri "/projects/:id"}
   :changes {:method :sse :uri "/projects/:id/events"}
   :signals {:method :sse :uri "/projects/:id/signals"}})

(defn project-live [id]
  (r/with-let [stream (http/execute :projects :changes {:path-params {:id id}})]
    (let [{:keys [data error message-count connected?]} @stream]
      (cond
        (= "unauthorized" error) [:p "Session ended."]
        (pos? message-count)     [:div
                                  [:h1 (:name data)]
                                  (when-not connected? [:p "Reconnecting…"])]
        error                    [:p {:role "alert"} "Could not connect. Trying again…"]
        :else                    [:p "Loading…"]))
    (finally (http/unsubscribe! stream))))

(defn project-page [id]
  ^{:key id} [project-live id])
```

Each `changes` frame is the whole project. There is no retry button because the client reconnects
by itself. `@stream` is never nil. A new handle derefs to
`{:sse? true :connected? false :message-count 0 :data nil :last-message nil :error nil}`.

| Key | Meaning |
| --- | --- |
| `:data` | Latest delivered frame: JSON with keyword keys, or the raw string if it does not parse. `:last-message` is an older name for it. |
| `:message-count` | Frames this stream delivered, equal ones included. Reconnects do not reset it. |
| `:connected?` | True once the server accepts, perhaps before any frame. |
| `:error` | nil, `"HTTP <status>"`, `"connection lost"` or `"unauthorized"`. Cleared by the next successful open. |

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:path-params` | No | | Map that fills the `:id` placeholders of the URI, percent-encoded. |
| `:params` | No | | Query params. Give strings, numbers or booleans. A vector or keyword is sent in its printed form, `[1 2]` or `:open`. |
| `:events` | No | `["changed"]` | Named events to deliver. The list replaces the default. Unnamed events and `"message"` always arrive. Other names are dropped without a trace. `"reconnect"` is reserved. |
| `:on-open` | No | | `(fn [])`, called on every connection, reconnects included, before its first frame. |
| `:on-message` | No | | `(fn [data])`, called after the handle updates. For side effects, not for rendering. |
| `:on-error` | No | | `(fn [message])` with the `:error` string, called after the handle updates. |

## Rules

- **Open the stream in the `r/with-let` binding, never in the render body.** In the body every
  render opens one more stream that nothing closes, and the view stays on "Loading…".
- Render straight from `(:data @stream)`. **Never fill an atom from `:on-message`**, and never
  copy frames into another atom or app-db. A copy outlives its stream and shows the previous ID's
  or user's frame. `:on-message` is for side effects such as a notification or a refresh.
- Loading is `(zero? (:message-count @stream))`. `(nil? @stream)` is never true, so a view that
  tests it shows nothing. Do not test `:data` either: a frame can be `null` or `false`.
- **Name the server's event in `:events` when it is not `changed`.** Only `changed`, `message` and
  unnamed events are delivered by default. Any other name is dropped without a trace, so the
  view stays on "Loading…" while `:connected?` is true. A server that sends `event: ticket`
  needs `{:path-params {:id id} :events ["ticket"]}` in the call. The list replaces the default,
  so name `changed` in it too when the server also sends that. `reconnect` is reserved.
- **Give `:params` strings, numbers or booleans.** A stream sends each value in its printed form,
  so a vector arrives as `[1 2]` and a keyword as `:open`. Only an HTTP GET sends
  `{:tag ["a" "b"]}` as `tag=a&tag=b` and a keyword by its name.
- A failure is the string in `:error`. Only `"unauthorized"` is final. After every other error, a
  404 included, the client keeps reconnecting until `unsubscribe!`. `:data` stays through errors,
  so in a `cond` test errors that must hide it, such as `"unauthorized"`, before `message-count`.
- **`(finally (http/unsubscribe! stream))` is required.** Without it the connection stays open
  after the view unmounts and keeps reconnecting. It is safe to call twice, and on nil.
- `with-let` does not rerun when arguments change. Key the owner: `^{:key id} [project-live id]`.
  Without the key the stream stays on the first ID. Use `^{:key [user-id id]}` if the owner can
  stay mounted across a login, because an open stream keeps the identity it connected with.
- **Calling `execute` again opens a second stream.** The first handle does not change and nothing
  closes the new one, so never add a retry button. Only HTTP reactions refresh this way.
- `http/raw-execute` throws on an `:sse` endpoint. Open a stream with `execute` in a view, or with
  `subscribe` outside one.
- A handle shows only its own stream, so two IDs of one endpoint can be on screen side by side.
- To share one stream, open it in the common parent and pass `(:data @stream)` down.
- Closing leaves the handle's last state as it was, `:connected?` included.
- An exception thrown by a callback reaches the console and the stream carries on.
- If React discards a first render, `finally` may never run and the stream leaks. Keep the
  owner mounted and put Suspense and error boundaries inside it, around the children.
- Each frame replaces `:data`, so a list view needs the whole list in every frame. Rendering
  `(:data @stream)` as the current state also relies on the server sending the current snapshot on
  every connection, reconnects included. Without that the view shows old data after a gap. Check
  the server against [sse-server.md](sse-server.md).

## A stream that only signals a change

When frames say "something changed" instead of carrying the state, use the callbacks to refresh
an HTTP read and render that. `:on-open` covers changes missed during a gap. Calling `execute` on
the HTTP endpoint again updates the first reaction, here `project`.

```clojure
(defn signalled-project [id]
  (r/with-let [opts     {:path-params {:id id}}
               refresh! #(http/execute :projects :detail opts)
               project  (refresh!)
               signal   (http/execute :projects :signals
                          (assoc opts :on-open refresh! :on-message (fn [_] (refresh!))))]
    [:h1 (or (:name (:data @project)) "Loading…")]
    (finally (http/unsubscribe! signal))))
```

## Own a stream outside a component

`http/subscribe` takes the same options and returns the same handle. It throws on an HTTP endpoint.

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
             :on-error #(js/console.warn "project stream:" %)})))
```

Call `stop!` on logout. No unmount closes this stream.

## Check

- The first frame arrives: `:message-count` leaves 0. If it does not, compare the server's event
  name with `:events`.
- A reconnect, a 401, and the connection closing on unmount.
- Compile and test with the consuming project's own build.
