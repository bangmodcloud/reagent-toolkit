# Websocket state, reconnects and pings

Aliases: `graphql-api` = `bangmod.graphql-api.core`, `r` = `reagent.core`.

Show whether live data is current, and decide when the websocket connects again. The API `:work` is
declared in [spec.md](spec.md) and has `:ws`. An app that shows no status needs nothing from here.

```clojure
(defn connection-status []
  (r/with-let [online?    (graphql-api/online-reaction)
               ready?     (graphql-api/ws-ready-reaction :work)
               last-close (graphql-api/last-close-reaction :work)]
    (cond
      (false? @online?) [:p {:role "status"} "You are offline. Showing the last known data."]
      (false? @ready?)  [:p {:role "status"}
                         "Connecting…"
                         (when-let [{:keys [code]} @last-close]
                           (str " (" code ")"))])))
```

| Call | Value of the reaction |
| --- | --- |
| `(graphql-api/ws-ready-reaction :work)` | `true`, `false`, or `nil` for an API without `:ws`. `false` until the first connection is ready. |
| `(graphql-api/last-close-reaction :work)` | `{:code 1006 :reason ""}`, or `nil` while no open connection was closed. It stays after a reconnect. |
| `(graphql-api/online-reaction)` | `false` as soon as the browser reports that it is offline. Works for an API without `:ws` too. |

## What happens by itself

| Event | Reaction of the library |
| --- | --- |
| The websocket closes | `ws-ready-reaction` and the `:connected?` of each live view turn `false`. Their `:data` stays. |
| 5 seconds later, and every 5 seconds | It connects again. `:reconnect-timeout` in `:ws` changes the time. |
| The browser is online again, or a hidden tab becomes visible | It connects at once if the websocket is down. |
| The connection is back | Every subscription is sent again, once, with the current token. See [auth.md](auth.md). |

## Rules

- **Do not subscribe again after a reconnect.** The library does it. A second `execute` with the names
  starts one more subscription, which nothing ends.
- **Queries and mutations are not sent again.** One that was on its way over the websocket fails after
  its `:timeout`, with the status -1. Keep them on HTTP with `:supported-operations #{:subscribe}`.
- A push that the server sent while the connection was down is gone. The server must push the
  current state when a subscription starts.
- **`last-close-reaction` stays nil while no connection opens.** It records only connections that
  were open, also one that the server then refuses, as the npm package `graphql-ws` does with the
  code 4403. To see "never connected", test `(false? @ready?)`.
- Test `ready?` with `false?`. `nil` means that the API has no websocket.
- Being ready does not prove that the network works. A dead network can go unnoticed for a minute
  or more, so show `online-reaction` too.
- Create the reactions in `with-let`, not in the render body. `ws-ready-reaction` opens the websocket
  if nothing has used the API yet.
- For one live view, its own `:connected?` is enough. See [subscription.md](subscription.md).

## Decide yourself when to reconnect

Turn off the library's timer and call `reconnect!`. It does nothing while the websocket is ready.

```clojure
(def patient-ws
  {:url               (str "wss://" js/window.location.host "/graphql")
   :reconnect-timeout graphql-api/disabled-auto-reconnect-timeout-ms})

(def waits [5000 10000 30000])

(defn keep-connected!
  "Call once at startup, for an API with patient-ws as its :ws."
  []
  (let [ready? (graphql-api/ws-ready-reaction :work)]
    (letfn [(check [attempts]
              (let [attempts (if @ready? 0 (inc attempts))]
                (when (pos? attempts)
                  (graphql-api/reconnect! :work))
                (js/setTimeout check (nth waits attempts (peek waits)) attempts)))]
      (js/setTimeout check (first waits) 0))))
```

- **Leave several seconds between two calls of `reconnect!`.** During an attempt that is still
  running it opens a second websocket beside the first. The first one then stays open, and when it
  closes, the API counts as down. A "Try again" button needs the same pause.
- Do not wait for a change of `ws-ready-reaction` to start the next attempt. A failed attempt goes
  from `false` to `false`, so nothing fires. Use a timer, as above.
- The two instant reconnects, for the network and for a visible tab, stay on.

## Pings

Proxies close a websocket that is quiet for too long. The library sends
`{"id":"keep-alive-ping","type":"ping"}` every 60 seconds on each API with `:ws`, and without the
`id` if `:sub-protocol` is `"graphql-transport-ws"`.

| Call | Effect |
| --- | --- |
| `:ping-interval-seconds 25` in `defapi` | Another interval. 0 or less sends none. |
| `(graphql-api/stop-ping :work)` | Stops them. |
| `(graphql-api/start-ping :work)` | Starts them again at the interval of the API. Does nothing if that is 0 or less. |
| `(graphql-api/ping-now :work)` | Sends one now. |

- Choose an interval below the idle time of the proxy, which is often 60 seconds.
- `:ping-interval-seconds` stands beside `:ws`, not inside it.
- A server that does not know `ping` may answer with an error. It is ignored.
- A ping only keeps the connection in use. It does not test whether the server still answers.

## Check

- Stop the server: the status appears and the pages keep their data. Start it: the status goes
  away and the data is current without a click.
- The network tab shows one websocket, and one `start` for each subscription, or `subscribe` with
  `"graphql-transport-ws"`.
