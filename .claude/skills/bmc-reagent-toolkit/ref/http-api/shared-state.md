# Read an endpoint's state without sending a request

Aliases: `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

For a component that shows what another component loaded, and for re-frame code that reads
responses from app-db. Pass the owner's value down where that is possible, and read the endpoint's
shared state only where it is not.

```clojure
(http/defapi :account {:base-url "/api"}
  {:me {:method :get :uri "/me"}})

;; Preferred. One owner sends the request and its children get the value.
(defn user-badge [user]
  [:span (:name user)])

(defn app-header []
  (r/with-let [me (http/execute :account :me)]
    [:header [user-badge (:data @me)]]))

;; Shared state. Sends nothing and shows what any caller last loaded on :account :me.
(defn sidebar-name []
  [:span (:name (:data @(http/get-data-reaction :account :me)))])

;; Optional, once at startup: mirror all shared state into re-frame app-db.
(defn init-http! []
  (http/init))
```

`(http/get-data-reaction api ep)` returns the same reaction on every call and sends nothing, so it
may be called in the render body. After `(http/init)` the same value is in app-db at
`[:_http-api :data api ep]`, here `(get-in db [:_http-api :data :account :me])`.

| Endpoint | What the shared state holds |
| --- | --- |
| HTTP | nil until the endpoint's first answer. Then the answer to the latest request sent to it: `{:success? true :data body}`, or `{:success? false :error error-map}` with the last good `:data` kept beside it. |
| SSE | The state map of the newest stream still open on the endpoint, even while it waits for its first frame. nil when no stream is open. |

## Rules

- **Shared HTTP state can hold another ID's or another user's data.** It keeps its value while a
  new request runs, and keeps the last good `:data` after a failure. For a screen that just
  mounted, render what `execute` returned: that reaction starts nil and never shows an earlier
  answer.
- Shared HTTP state fits one more case: showing the endpoint's last answer at once when a screen
  opens again, whoever it was loaded for.
- Remounting a view does not clear shared state. After a logout it still holds the previous
  user's HTTP answers. An app that reads it must leave with a full page load,
  `(js/window.location.assign "/login")`. See [../app/session.md](../app/session.md).
- Shared SSE state changes when a second stream opens on the endpoint: it shows that stream, with
  nil `:data` until its first frame. When the newest stream closes, it falls back to the one
  opened before, or to nil. A stream that a 401 ended counts as closed.
- **Never mount a stream's owner only while the shared value is empty.** Opening fills the value,
  the owner unmounts and closes the stream, the value is nil again, and the loop repeats.
- With several streams open on one endpoint, read each handle. To share one stream, open it in
  the common parent and pass `(:data @stream)` down.
- `get-data-reaction` throws `No reaction for account/me — was it declared with defapi?` when the
  endpoint is not declared. Require the namespace with the `defapi` first.
- `(http/init)` is optional and needs re-frame, which the library brings in. Call it once at
  startup. It fills `[:_http-api :data]` at once and then on every change.
- Never copy a response into app-db or an atom yourself. Render from what `execute` returned, or
  read the shared state.
