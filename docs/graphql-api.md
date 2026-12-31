# reagent-graphql-api

Describe your GraphQL queries once as Clojure data, then use their answers in
[Reagent](https://reagent-project.github.io/). Queries and mutations go over HTTP or a
websocket. Subscriptions follow live data for as long as a component shows it, and they come
back by themselves after the connection was lost.

> **Not on Clojars yet.** The library comes with the next release after 0.11.0. Until
> then, [use it from a checkout](../README.md#use-reagent-graphql-api-before-its-release).

[Write a spec](#write-a-spec) · [One record](#show-one-record) ·
[Mutations](#send-a-mutation) · [Live data](#show-live-data) · [Auth](#auth) ·
[Connection](#the-connection) · [API reference](#api-reference) ·
[What the server needs](#what-the-server-needs)

| When you need… | Call | What you get |
| --- | --- | --- |
| An answer that every caller asks for in the same way | `graphql-query`, then `get-data-reaction` | A reaction of the shared answer |
| [The answer to one specific call](#show-one-record) | `graphql-query` | A core.async channel. Take one answer from it. |
| [One record in several places](#show-a-record-in-several-places) | `graphql-query` with a `:query-id`, then `get-data-reaction` | A reaction of the answer for this record |
| [To change something on the server](#send-a-mutation) | `graphql-mutate` | The same kind of channel |
| [Data that stays current](#show-live-data) | `graphql-subscribe` with a `:query-id`, then `get-data-reaction` | A reaction of the latest push |

## Quick start

Suppose your server answers `query { products { id name } }` at `/graphql`. Call
`(init-api!)` once when the app starts, before the first render. Then render
`[product-list]`.

```clojure
(ns example.products
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn init-api! []
  (graphql-api/make-api :shop
    {:http {:url "/graphql"}}
    {:query [[:products [:_props :id :name]]]}))

(defn product-list []
  (r/with-let [_        (graphql-api/graphql-query :shop :products)
               products (graphql-api/get-data-reaction :shop :query :products)]
    (let [{:keys [data errors] :as response} @products]
      (cond
        (nil? response) [:p "Loading…"]
        errors          [:p {:role "alert"} "Could not load the products."]
        :else           [:ul
                         (for [{:keys [id name]} (:products data)]
                           ^{:key id} [:li name])]))))
```

You should see “Loading…” and then the names. `:shop` is your name for this API.

**Keep `graphql-query` in the `r/with-let` bindings.** They run once per mount. In the
render body it would send a request on every render.

### What does the view see?

| State | Value of `@products` |
| --- | --- |
| No answer yet | `nil` |
| Success | `{:data {:products [{:id "1" :name "Tea"}]}}` |
| The query failed | `{:errors [{:message "…"}]}`, perhaps with `:data` for the parts that worked |
| The request failed | `{:errors [{:message "…" :extensions {:status 500}}]}`. The status is `0` without a connection and `-1` after a timeout. |

Test `:errors` before you use `:data`. For a message, write
`(or (:message (first errors)) "Could not load.")`. The fallback matters, because over a
websocket `:errors` can also be a single map instead of a list.

While a later request runs, the earlier answer stays visible. To refresh the list, call
`(graphql-api/graphql-query :shop :products)` again, for example from a button.

## Write a spec

The last argument of `make-api` holds your queries. Each one is a vector: the name, a map
of options if it needs any, then the fields.

```clojure
(ns example.shop-spec)

(def shop-spec
  {:query
   [[:products [:_props :id :name]]
    [:product {:fn-args [:id :ID!]}
     [:_props :id :name]
     [:maker
      [:_props :name]
      [:address [:_props :city]]]]
    [:related {:fn-args [:ids "[ID!]!"] :alias-of :productsByIds}
     [:_props :id :name]]
    [:search {:fn-args [:text :String!]}
     [:_on :Product [:_props :id :name]]
     [:_on :Shop [:_props :id :city]]]
    [:version]]

   :mutation
   [[:renameProduct {:fn-args [:id :ID! :name :String!]}
     [:_props :id :name]]]

   :subscription
   [[:stock {:fn-args [:productId :ID!]}
     [:_props :productId :quantity]]
    [:orders {:fn-args [:accessToken :String!]}
     [:_props :id :total]]
    [:notice [:_props :id :text]]]})
```

`:product` above becomes this query.

```graphql
query product($id: ID!) {
  product(id: $id){
    id
    name
    maker {
      name
      address {
        city
      }
    }
  }
}
```

| Form | Meaning |
| --- | --- |
| `[:_props :id :name]` | Fields without fields of their own |
| `[:maker …]` | A field with fields of its own, at any depth |
| `[:_on :Product …]` | Fields to read only from this type, for a union or an interface |
| `[:version]` | A query without arguments or fields |

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:fn-args` | No | | The arguments, each a name followed by its GraphQL type. Write a list type as a string, as in `[:ids "[ID!]!"]`. |
| `:alias-of` | No | | The name the server knows, when your own name for this query is a different one. |

The answer uses your name, so `:related` arrives in `(:related data)`.

Both options belong to the query itself. Fields below it cannot take arguments or an
alias. `make-api` throws for that, and for an argument without a type. The message names
the query and the field.

## Show one record

An API keeps one shared answer for each query name. With arguments, that answer may belong
to another record. So take the answer to your own call from the channel instead.

```clojure
(ns example.product
  (:require [bangmod.graphql-api.core :as graphql-api]
            [clojure.core.async :as a]
            [reagent.core :as r]))

(defn product-info [id]
  (r/with-let [answer (r/atom nil)
               _      (a/take! (graphql-api/graphql-query :shop :product {:id id})
                               #(reset! answer %))]
    (let [{:keys [data errors] :as response} @answer]
      (cond
        (nil? response)         [:p "Loading…"]
        errors                  [:p {:role "alert"} "Could not load the product."]
        (nil? (:product data))  [:p "There is no such product."]
        :else                   [:h1 (get-in data [:product :name])]))))

(defn product-page [id]
  ^{:key id} [product-info id])
```

The variables are a map from argument name to value. The `:key` mounts a new
`product-info` for each `id`, because `r/with-let` does not run again when the arguments
change.

**Why not read the shared answer?** It is the one that *arrived* last. If you ask for
product 1 and then for product 2, and the first answer takes longer, the shared answer ends
up as product 1. Every channel still gets its own.

### Show a record in several places

A channel belongs to one call. When several components show the same record, keep its answer
under an id. Pass `{:query-id …}` as the first argument, to the query and to everybody who
reads it.

```clojure
(defn load-product! [id]
  (graphql-api/graphql-query {:query-id [:product id]} :shop :product {:id id}))

(defn product-name
  "Shows what load-product! has loaded. Sends nothing."
  [id]
  (r/with-let [product (graphql-api/get-data-reaction {:query-id [:product id]}
                                                      :shop :query :product)]
    [:span (get-in @product [:data :product :name] "…")]))
```

- **The id does not save a request.** `graphql-query` sends one on every call. The id only
  decides where the answer is kept, apart from the shared one. The channel delivers it as well.
  So let one component call `load-product!`, in its `r/with-let` bindings, and the others only
  read.
- **The answer stays until [`clear-cache!`](#read-and-refresh-an-answer)**, also when no
  component shows it any more. It is there at once when the user comes back, but every new id
  adds one more. For a search text, or anything else with many values, use the channel.
- `graphql-mutate` takes `:query-id` in the same way.

[Choose the id](#choose-the-id) as for a subscription. When `id` can change while
`product-name` is on the page, give it a `:key` as above.

## Send a mutation

`graphql-mutate` works like `graphql-query`. It returns a channel with the answer to this
call.

```clojure
(ns example.mutation
  (:require [bangmod.graphql-api.core :as graphql-api]
            [clojure.core.async :as a]))

(defn outcome
  "nil for a success, else a message to show. The answer is nil after the timeout."
  [{:keys [errors] :as answer}]
  (cond
    (nil? answer) "The server did not answer. Check whether the change was saved."
    errors        (or (:message (first errors)) "Could not save the change.")))

(defn mutate!
  "Sends a mutation. Returns a promise of its outcome."
  [mutation variables]
  (js/Promise.
    (fn [resolve _]
      (let [answer (graphql-api/graphql-mutate :shop mutation variables)]
        (a/go (resolve (outcome (first (a/alts! [answer (a/timeout 15000)])))))))))
```

**Always wait with a timeout.** An answer that was on its way over a websocket never
arrives when the connection drops. HTTP has no time limit either, unless you
[set one](#configure-an-api).

### Submit a form

`mutate!` returns what a [reagent-form](form.md) submission expects: a promise of `nil`, or
of a message.

```clojure
(ns example.rename-product
  (:require [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [bangmod.graphql-api.core :as graphql-api]
            [example.mutation :refer [mutate!]]
            [reagent.core :as r]))

(defn rename-product [{:keys [id name]}]
  (r/with-let [f      (form/create-form :rename-product {:initial-values {:name name}})
               submit (form/create-form-submission f [_ {:keys [name]} dispatch]
                        (dispatch
                          (.then (mutate! :renameProduct {:id id :name name})
                                 (fn [message]
                                   (when-not message
                                     (graphql-api/graphql-query :shop :products))
                                   message))))]
    [:form {:on-submit submit}
     [:label "Name " [:input (form-api/register-field f :name {})]]
     (when-let [message (form-api/get-form-display-error f)]
       [:p {:role "alert"} message])
     [:button {:type "submit" :disabled (boolean (form-api/get-is-submitting f))} "Rename"]]))
```

A mutation does not update your queries. This form asks for `:products` again after a
success, so every list that reads the shared answer shows the new name.

## Show live data

Subscriptions need a websocket. Add `:ws` to the options, and the subscriptions to the
spec.

```clojure
(ns example.shop-api
  (:require [bangmod.graphql-api.core :as graphql-api]
            [example.shop-spec :refer [shop-spec]]))

(defn init-api! []
  (graphql-api/make-api :shop
    {:http {:url "/graphql"}
     :ws   {:url "wss://shop.example.com/graphql"
            :supported-operations #{:subscribe}}}
    shop-spec))
```

Without `:supported-operations`, queries and mutations use the websocket too, and `:http`
is not used.

Then subscribe in the component that shows the data.

```clojure
(ns example.stock
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn stock-info [id]
  (r/with-let [opts  {:query-id [:stock id]}
               _     (graphql-api/graphql-subscribe opts :shop :stock {:productId id})
               stock (graphql-api/get-data-reaction opts :shop :subscription :stock)]
    (let [{:keys [data errors] :as response} @stock]
      (cond
        (nil? response) [:p "Loading…"]
        errors          [:p {:role "alert"} "Could not load the stock."]
        :else           [:p (get-in data [:stock :quantity]) " in stock"]))
    (finally (graphql-api/graphql-unsubscribe opts :shop :stock))))

(defn stock-level [id]
  ^{:key id} [stock-info id])
```

Render `[stock-level 1]` and `[stock-level 2]` side by side, and each follows its own product.

- **Subscribe in the `r/with-let` bindings and unsubscribe in its `finally`.** The bindings run
  once, when the component mounts. The `finally` runs when it unmounts.
- **Pass the same `opts` to all three calls.** `:query-id` gives this subscription an answer of
  its own.
- **Give the component a `:key` when its `id` can change.** The bindings do not run again for a
  new `id`, so without the key it would stay on the first product.

Each push replaces the one before it. Let the server send the complete current state, and
send it as soon as a subscription starts.

### Choose the id

Put everything into the id that decides the answer. These are all variables except
`:accessToken`. With a product and a warehouse, write
`{:query-id [:stock product-id warehouse-id]}`.

- **Components with the same id share one subscription and one answer.** Only the first one
  sends something.
- An id belongs to one name of one API. The same id on another subscription is another answer.
- Write a vector such as `[:stock id]` and not only `id`. A `nil` id means *no id*, and the call
  would use the [shared answer](#one-subscription-for-the-whole-app).

**One id cannot hold two answers.** When a component subscribes with the same id and *different*
variables, it replaces the subscription for all components with that id. All of them then show
the later answer, and they still do after the later component has gone. So put the missing
variable into the id.

### When does it end?

The library counts the callers of each id. `graphql-subscribe` adds one, and
`graphql-unsubscribe` takes one away. The last one ends the subscription and removes the answer.

This makes `finally` safe when the user moves to another page. React renders the next page
before it unmounts the old one. If both use the same id, the count goes from 1 to 2 and back
to 1, and the subscription goes on without a break.

**So the two calls must come in pairs.** In a render body or a click handler,
`graphql-subscribe` with an id adds a caller every time, and the subscription never ends.

### One subscription for the whole app

Without `opts`, everybody who names a subscription shares one answer. That suits data that
exists only once. One component near the root subscribes, and the others read it by name.

```clojure
(ns example.notice
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn notice-bar
  "Render this once, near the root."
  []
  (r/with-let [_      (graphql-api/graphql-subscribe :shop :notice)
               notice (graphql-api/get-data-reaction :shop :subscription :notice)]
    [:p {:role "status"} (get-in @notice [:data :notice :text])]))

(defn notice-mark
  "Reads the same answer, anywhere on the page. Sends nothing."
  []
  (r/with-let [notice (graphql-api/get-data-reaction :shop :subscription :notice)]
    (when (get-in @notice [:data :notice]) [:span "!"])))
```

- **These callers are not counted.** One `graphql-unsubscribe` without `opts` ends the
  subscription for everyone, even for a page that has just subscribed. So `notice-bar` has no
  `finally`.
- The subscription stays open until you end it, for example when the user
  [signs out](#sign-out).
- There is one answer for each name. Other variables replace the subscription and empty the
  answer.
- **Never let two components subscribe to one name with different variables.** If both do it in
  their render body and read the answer, they take the subscription from each other on every
  render, forever. Give each of them a `:query-id` instead.

## Read and refresh an answer

`get-data-reaction` takes the API, the type (`:query`, `:mutation` or `:subscription`) and
the name. With `opts` in front it reads the answer of that id, and without them the shared one.
It sends nothing. The reaction holds the last answer, or `nil`. For a name that the spec does
not have, the call returns `nil` instead of a reaction.

| To… | Call |
| --- | --- |
| Ask the server for a new first push, and keep the old answer until it is there | `(graphql-api/resubscribe! opts :shop :stock)` |
| Run a function once, on the next push | `(graphql-api/on-next-push! opts :shop :stock 5000 f)` |
| See the variables that the answer belongs to | `(graphql-api/subscribed-variables opts :shop :stock)` |
| End a shared subscription and keep the last answer | `(graphql-api/graphql-unsubscribe :shop :notice)` |
| End a shared subscription and empty the answer | `(graphql-api/clear-subscription! :shop :notice)` |
| Empty the answers of all APIs, those with an id too | `(graphql-api/clear-cache!)` |

Leave `opts` out of the first three calls for a shared answer.

- `on-next-push!` calls `f` with the push, or with `nil` after the 5000 ms. It also calls
  `f` with `nil` when something empties the answer first, such as new variables. So treat
  `nil` as “no push”, not as a timeout.
- **`clear-cache!` is for a logout.** The subscriptions keep running, but a component that is
  still on the page reads `nil` from then on, even after the next push. Call `resubscribe!`
  with the same `opts` to fill its answer again. A reconnect does that too.
- **Do not call `clear-subscription!` for an id that is on the page.** It also takes `opts`, and
  then ends the subscription for all callers and forgets their number. A component that is still
  there stays empty. When it unmounts later, its `finally` can end the subscription of a new
  component with the same id. Leave the ending to the `finally`.

## Auth

### A token in the variables

Many servers check a token for every subscription. Declare it as an argument named
`:accessToken` and pass it like any other variable.

```clojure
(ns example.session
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

;; {:token "…" :user-id "…"} while somebody is signed in, else nil
(defonce session (r/atom nil))

(defn init-auth! []
  (graphql-api/set-auth-provider! (fn [] @session)))

(defn start-session!
  "After a login, and after every refresh of the token."
  [token user-id]
  (reset! session {:token token :user-id user-id})
  (graphql-api/auth-changed!))

(defn my-orders []
  (r/with-let [opts   {:query-id [:orders]}
               _      (graphql-api/graphql-subscribe opts :shop :orders
                                                     {:accessToken (:token @session)})
               orders (graphql-api/get-data-reaction opts :shop :subscription :orders)]
    (let [{:keys [data errors] :as response} @orders]
      (cond
        (nil? response) [:p "Loading…"]
        errors          [:p {:role "alert"} "Could not load your orders."]
        :else           [:ul
                         (for [{:keys [id total]} (:orders data)]
                           ^{:key id} [:li "Order " id ": " total])]))
    (finally (graphql-api/graphql-unsubscribe opts :shop :orders))))

(defn app
  "The root component. Shows the pages of a user only while somebody is signed in."
  []
  (if-let [{:keys [user-id]} @session]
    ^{:key user-id} [:main [my-orders]]
    [:p "Please sign in."]))
```

Call `(init-auth!)` once at startup, before `make-api`. Its function is the *provider*. It
tells the library who is signed in.

**A new token reaches the server through `auth-changed!`.** `my-orders` reads the token only
once, when it mounts. After that, `auth-changed!` sends every running subscription of the
current user that has an `:accessToken` again, once, with the token of the provider. The answer
stays on the page meanwhile. The token is not part of the id, so a component that mounts later
joins the same subscription.

The provider also decides what a reconnect sends:

- For the same user, every subscription goes out with the current token.
- After a change of user, the old user's subscriptions are not sent again, and their answers
  are emptied.

**Without a provider, `auth-changed!` does nothing.** A subscription keeps the token of its
start, also after a reconnect. When another component subscribes with the same id and a new
token, the subscription starts again for both. The answer is emptied first, because it could
belong to somebody else.

The provider adds no token by itself. A call without `:accessToken` in its variables is
sent without one.

### A token in the HTTP headers

Give `:impl` a function. It runs for every request, so the header always holds the current
token.

```clojure
(defn init-api! []
  (graphql-api/make-api :shop
    {:http {:url  "/graphql"
            :impl (fn []
                    {:headers {"Authorization" (str "Bearer " (:token @session))}})}}
    {:query [[:products [:_props :id :name]]]}))
```

Write header names as strings. A keyword makes the request fail. When the server refuses a
request, the status is at `(-> errors first :extensions :status)`.

### Sign out

The safest way is to load a new page after the server has ended the session. That closes
the websocket and removes every answer.

```clojure
(defn sign-out! []
  (js/window.location.assign "/login"))
```

To stay on the page, do these three steps in this order.

```clojure
(defn sign-out-in-place! []
  ;; 1. The app shows the login page now. Every page unmounts, and its finally ends its
  ;;    subscriptions.
  (reset! session nil)
  ;; 2. End the shared subscriptions, which have no finally.
  (graphql-api/clear-subscription! :shop :notice)
  ;; 3. Empty every answer that is left, such as those of queries.
  (graphql-api/clear-cache!))
```

- Step 1 only works if your root component shows the pages of a signed-in user while
  `@session` is set, and nothing of them otherwise, as `app` does.
- **A component that subscribes with an id needs its `finally`.** Without one the server goes
  on sending the user's data after the sign-out.
- **Sign one user out before the next one signs in**, so that the old pages are gone by then.
  Otherwise the new pages take over every subscription without a token from the first user, and
  the next reconnect ends it.
- An answer that is still on its way arrives after step 3 and is kept again, as the shared one
  or under its id. Show data that belongs to a user from the
  [channel of its call](#show-one-record), or load a new page.
- The websocket stays open. If your server reads the user when the connection opens, from a
  cookie or from `:connection-init-payload`, only a new page changes that user.

## The connection

```clojure
(ns example.connection
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn connection-status []
  (r/with-let [online?    (graphql-api/online-reaction)
               ready?     (graphql-api/ws-ready-reaction :shop)
               last-close (graphql-api/last-close-reaction :shop)]
    (cond
      (not @online?) [:p {:role "status"} "You are offline."]
      (not @ready?)  [:p {:role "status"} "Connecting… "
                      (when-let [{:keys [code reason]} @last-close]
                        (str "Last closed with " code " " reason))])))
```

| Reaction | Value |
| --- | --- |
| `(ws-ready-reaction api)` | `true` while the websocket works, `false` while it does not, `nil` for an API without `:ws` |
| `(last-close-reaction api)` | `{:code 1006 :reason ""}` for the last time the websocket closed, else `nil` |
| `(online-reaction)` | `false` as soon as the browser knows that it is offline. The websocket may notice much later. |

`last-close-reaction` does not count a connection that never opened, for example while the
server is down. Use `ws-ready-reaction` to see that.

### After a lost connection

The library connects again after 5 seconds, and keeps trying. It tries at once when the
browser is back online or when a hidden tab becomes visible.

Then it sends every subscription again, once. Their answers stay on the page meanwhile.
Queries and mutations are not sent again, so [wait for them with a timeout](#send-a-mutation).

### Your own retry policy

Turn off the library's timer with `disabled-auto-reconnect-timeout-ms` and call
`reconnect!` yourself. It does nothing while the connection works.

```clojure
(def retrying-ws
  {:url               "wss://shop.example.com/graphql"
   :reconnect-timeout graphql-api/disabled-auto-reconnect-timeout-ms})

(def waits [5000 10000 30000])

(defn keep-connected!
  "Call once, after make-api with retrying-ws. Waits longer after each attempt."
  []
  (let [ready? (graphql-api/ws-ready-reaction :shop)]
    (letfn [(check [attempts]
              (let [attempts (if @ready? 0 (inc attempts))]
                (when (pos? attempts)
                  (graphql-api/reconnect! :shop))
                (js/setTimeout check (nth waits attempts (peek waits)) attempts)))]
      (js/setTimeout check (first waits) 0))))
```

Leave several seconds between two calls. `reconnect!` during an attempt that is still
running opens a second connection beside it.

### Pings

Many proxies close a websocket that is quiet for a while. So the library sends
`{"id":"keep-alive-ping","type":"ping"}` every 60 seconds. Change the time with
[`:ping-interval-seconds`](#configure-an-api). Your server may ignore this message or answer
with an error. Neither disturbs anything.

`stop-ping` ends the pings of one API, `start-ping` starts them again, and `ping-now` sends
one at once.

## re-frame

The library keeps its connections in the re-frame app-db, under `:re-graph`. **An event that
replaces the whole app-db removes them.** Requests then go to the address of the page, and
no answer is right. So run an event such as `:initialize-db` before `make-api`, and let
later events change only their own keys.

To read the answers from app-db, call `(graphql-api/init)` once at startup. It copies them
to these paths.

| Answer | Path in app-db |
| --- | --- |
| Shared | `[:_graphql-api :data api type name]` |
| With a `:query-id` | `[:_graphql-api :by-id api type name id]` |

```clojure
(rf/reg-sub :notice-text
  (fn [db _]
    (get-in db [:_graphql-api :data :shop :subscription :notice :data :notice :text])))

(rf/reg-sub :stock-quantity
  (fn [db [_ id]]
    (get-in db [:_graphql-api :by-id :shop :subscription :stock [:stock id]
                :data :stock :quantity])))
```

The app-db only gets copies. A component still has to subscribe with `graphql-subscribe`.

## Configure an API

`(make-api api-name options spec)` takes these options. **Call it once for each API, at
startup.** A second call for the same name, for example after a hot reload, opens another
websocket and leaves the first one open.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:http` | No | | A map with the `:http` options below. |
| `:ws` | For subscriptions | | A map with the `:ws` options below. Without it the API uses HTTP only. |
| `:ping-interval-seconds` | No | `60` | Seconds between two [pings](#pings). `0` or less sends none. |

Options in `:http`:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:url` | No | `/graphql` on the page's host | The address for queries and mutations. |
| `:impl` | No | | Options for every request, or a function that returns them: `:headers`, a map with string keys, `:timeout` in milliseconds, and `:with-credentials?`. Cookies are sent to other hosts too, unless this is `false`. |

Options in `:ws`:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:url` | No | `/graphql-ws` on the page's host | The address, starting with `wss://` or `ws://`. |
| `:supported-operations` | No | `#{:subscribe :query :mutate}` | What uses the websocket. The rest uses HTTP. |
| `:reconnect-timeout` | No | `5000` | Milliseconds to wait before connecting again. |
| `:connection-init-payload` | No | `{}` | A map that the server gets as the first message of every connection. It is read once, at `make-api`. |

## API reference

All functions are in `bangmod.graphql-api.core`. `api` and `q` are keywords, the name of the
API and of the query.

| Call | What it does and returns |
| --- | --- |
| `(make-api api options spec)` | Declares an API and opens its websocket, if it has one. Ignore what it returns. |
| `(graphql-query opts api q variables)` | Sends a query. Returns a channel that delivers one answer. |
| `(graphql-mutate opts api q variables)` | Sends a mutation. Returns the same kind of channel. |
| `(graphql-subscribe opts api q variables)` | Starts a subscription, or replaces it when the variables changed. With an id it adds a caller. |
| `(graphql-unsubscribe opts api q)` | With an id, takes one caller away. The last one ends the subscription and removes the answer. Without an id, ends the subscription and keeps its last answer. |
| `(get-data-reaction opts api type q)` | A reaction of the answer. |
| `(resubscribe! opts api q)` | Starts the subscription again with the same variables. Does nothing if it is not running. |
| `(subscribed-variables opts api q)` | The variables it runs with, or `nil`. |
| `(on-next-push! opts api q timeout-ms f)` | Calls `f` once, with the next push or with `nil`. |
| `(clear-subscription! opts api q)` | Ends the subscription for everyone, empties its answer and forgets its variables and callers. |
| `(clear-cache!)` | Empties the answers of all APIs. |
| `(set-auth-provider! f)` | `f` takes no arguments and returns `{:token … :user-id …}`. `nil` removes it. |
| `(auth-changed!)` | Tells the library that the token or the user has changed. |
| `(ws-ready-reaction api)` | See [The connection](#the-connection). |
| `(last-close-reaction api)` | See [The connection](#the-connection). |
| `(online-reaction)` | See [The connection](#the-connection). |
| `(reconnect! api)` | Connects now, unless the websocket works. |
| `disabled-auto-reconnect-timeout-ms` | A value for `:reconnect-timeout` that turns off the library's own timer. |
| `(start-ping api)`, `(stop-ping api)`, `(ping-now api)` | See [Pings](#pings). |
| `(init)` | Copies all answers to app-db, see [re-frame](#re-frame). |

`opts` and `variables` may be left out everywhere. `opts` is a map with one option:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:query-id` | No | The shared answer | Any value. The call then works with the answer of this id. See [Choose the id](#choose-the-id). |

A call without `opts`, with `{}` or with a `nil` id works with the shared answer.

| Error | Thrown by | Cause |
| --- | --- | --- |
| `Query not found: product in API: shop` | `graphql-query` | The spec has no query with this name, or `make-api` has not run yet. |
| `Mutation not found: …` | `graphql-mutate` | The same for a mutation. |
| `Subscription not found: …` | `graphql-subscribe` | The same for a subscription. |
| `graphql-api: the field :x of the query :y has :fn-args. …` | `make-api` | Only the query itself can take arguments. |
| `graphql-api: the field :x of the query :y has :alias-of. …` | `make-api` | Only the query itself can have an alias. |
| `graphql-api: the query :y has an odd number of items in :fn-args, …` | `make-api` | An argument has no type. |

## What the server needs

**HTTP.** The library sends a `POST` with a JSON body, `{"query": …, "variables": …}`. The
answer needs the header `Content-Type: application/json`. With another type, such as
`application/graphql-response+json`, you get the text instead of the data. If your server
prefers that one, ask for JSON with `:impl {:headers {"Accept" "application/json"}}`.

**Websocket.** The server must speak the older protocol, whose subprotocol is named
`graphql-ws`. It is the one of the npm package `subscriptions-transport-ws`. The newer
`graphql-transport-ws`, which the npm package `graphql-ws` speaks, does not work: the
connection is refused and `ws-ready-reaction` stays `false`. The package and the older
protocol share a name, so check the server for the subprotocol.
