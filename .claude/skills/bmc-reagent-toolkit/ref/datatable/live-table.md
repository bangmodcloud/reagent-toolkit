# Table over a list that an SSE stream keeps current

Aliases: `dtable` = `bangmod.datatable.core`, `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

The rows come from an `:sse` endpoint whose every frame is the whole list, and the table follows
each frame. Its loading test, its error states and its cleanup differ from a table over a request,
which is in [client-table.md](client-table.md).

```clojure
(http/defapi :live-users {:base-url "/api"}
  {:all {:method :sse :uri "/users/events"}})

(defn live-user-table []
  (r/with-let [stream (http/execute :live-users :all)
               table  (dtable/create {:data stream :row-fetcher #(:data %)})]
    (let [{:keys [error message-count connected?]} @stream]
      [:<>
       (cond
         (= "unauthorized" error) [:p "Session ended."]
         (pos? message-count)     [:<>
                                   (when-not connected? [:p "Reconnecting…"])
                                   (if (empty? (:rows @table))
                                     [:p "No users."]
                                     [:table.table
                                      [:thead [:tr [:th "Name"] [:th "Age"]]]
                                      [:tbody
                                       (dtable/table-rows table [{:keys [name age]}]
                                         [:tr [:td name] [:td age]])]])]
         error                    [:p {:role "alert"} "Could not connect. Trying again…"]
         :else                    [:p "Loading…"])
       (when-not (= "unauthorized" error)
         [dtable/pagination table])])
    (finally (http/unsubscribe! stream))))
```

| Option of `create` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:data` | Yes | | The stream handle that `http/execute` returned, **not its value**. |
| `:row-fetcher` | Yes here | `identity` | `#(:data %)`. The handle derefs to a state map with the latest frame under `:data`. |
| `:page-size` | No | `10` | Rows per page, a positive integer. |
| `:row-key` | No | `:id` | Function of a row that returns its React key. Pass it when rows have no `:id`. |

## Rules

- **End the `with-let` with `(finally (http/unsubscribe! stream))`.** Without it the connection
  stays open after the component is gone. The outer `let` of a form-2 component has no step in
  which to close a stream, so use `r/with-let`.
- **Loading is `(zero? (:message-count @stream))`.** The handle is never nil, so `(nil? @stream)`
  never shows the loading text. From the start it derefs to a map with `:connected? false`,
  `:data nil`, `:message-count 0` and `:error nil`.
- **Name the server's event in `:events` when it is not `changed`**:
  `(http/execute :live-users :all {:events ["users"]})`. A frame that the server names with
  `event:` arrives only if the name is in `:events`, which is `["changed"]` by default. For any
  other name `:message-count` stays 0 and the view stays on the loading text. Unnamed frames
  always arrive.
- `http/execute` and `dtable/create` go in the bindings. In the body every render would open
  another stream and make a new table on page 1.
- Pass `stream`, not `@stream`, which is fixed at the state before the first frame. Keep
  `:row-fetcher #(:data %)` too. The handle derefs to a state map, and without the fetcher the
  table throws "datatable: the rows must be a collection".
- Render from the handle. Never fill another atom from `:on-message`. A copy outlives its stream
  and shows the previous list.
- Every frame replaces `:data`, so the server must send the whole list as a JSON array in every
  frame, and the current list as the first frame of every connection, reconnects included. A
  frame that is a single object makes the table throw "datatable: the rows must be a collection".
- `:error` is a string: `"HTTP <status>"`, `"connection lost"` or `"unauthorized"`. Only
  `"unauthorized"` is final. After any other error the client reconnects by itself, so there is no
  retry button. Calling `execute` again would open a second stream.
- The last list stays through an error, so the rows remain while the stream reconnects. Test
  `"unauthorized"` before `message-count`, or the rows of an ended session stay on screen. Hide
  the pagination for it too, as the example does: the table still holds that list.
- The table keeps its page while frames arrive. When the list shrinks, the last page that exists
  shows. Pages count from 1.
- Rows without an `:id` need `:row-key`, such as `{:row-key :employee-id}`. Without it they are
  keyed by their index.
- More on the handle and its options is in [sse-view.md](../http-api/sse-view.md).
- Never give an `:sse` endpoint to `serverside-data`. Every page change would open another
  stream.
- The bindings do not run again when the component's arguments change. Key the component,
  `^{:key id} [live-team-table id]`, so that another id opens its own stream.

## Check

- The first frame replaces the loading text. A later frame updates the rows and keeps the page.
- Leaving the page closes the connection. Look at the network panel.
- Compile and test with the consuming project's own build.

For a record count, a page count or a button for the last page, read [total.md](total.md).
