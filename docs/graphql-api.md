# reagent-graphql-api

Describe your GraphQL queries once as Clojure data, then use their answers in
[Reagent](https://reagent-project.github.io/). A component makes one call when it mounts and
derefs what it gets back. Queries and mutations go over HTTP or a websocket. Subscriptions
follow live data, and they come back by themselves after the connection was lost.

The library is built on [re-graph](https://github.com/oliyh/re-graph), which sends the requests
and runs the websocket. This library adds the spec, the handles to deref, the tokens, and the
restart of subscriptions after a lost connection. You do not call re-graph yourself.

The library is available from 0.11.1 on, see [Installation](../README.md#installation).

[Write a spec](#write-a-spec) · [Refresh](#refresh-or-ask-for-something-else) ·
[Mutations](#send-a-mutation) · [Live data](#show-live-data) · [Auth](#auth) ·
[Many readers](#one-answer-for-many-readers) · [Connection](#the-connection) ·
[API reference](#api-reference) · [What the server needs](#what-the-server-needs)

| When you need… | Call | What you get |
| --- | --- | --- |
| Data for a Reagent view, once or live | `(graphql-api/execute api query opts)` | A handle. Deref it in the view. |
| [The view's data once more, or for other arguments](#refresh-or-ask-for-something-else) | `(graphql-api/execute handle opts)` | The same handle, which then shows the new answer. |
| [One specific request's result](#send-a-mutation), as for a mutation | `(graphql-api/raw-execute api query opts)` | A core.async channel. Take one result from it. |
| [Live data outside a component](#live-data-outside-a-component) | `(graphql-api/subscribe api query opts)` | The same handle as `execute` on a subscription. |
| [One answer that many places read by its name](#one-answer-for-many-readers) | `graphql-query` or `graphql-subscribe`, then `get-data-reaction` | A reaction of the answer that they share. |

`opts` is optional everywhere.

## Quick start

Suppose your server answers `query { product(id: 42) { id name } }` at `/graphql`. Put the
declaration and the view in the same namespace to start. Render `[product-page 42]` in your app.

```clojure
(ns example.product
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(graphql-api/defapi :shop
  {:http {:url "/graphql"}}
  {:query [[:product {:fn-args [:id :ID!]}
            [:_props :id :name]]]})

(defn product-info [id]
  (r/with-let [product (graphql-api/execute :shop :product {:params {:id id}})]
    (let [{:keys [success? data error] :as answer} @product]
      (cond
        (nil? answer)  [:p "Loading…"]
        (not success?) [:div
                        [:p {:role "alert"} (:message error)]
                        [:button {:type "button"
                                  :on-click #(graphql-api/execute product)}
                         "Retry"]]
        (nil? data)    [:p "There is no such product."]
        :else          [:h1 (:name data)]))
    (finally (graphql-api/unsubscribe! product))))

(defn product-page [id]
  ^{:key id} [product-info id])
```

You should see “Loading…” and then the name, or an error with a retry button. `:shop` is your
name for this API.

- **Keep `execute` in the `r/with-let` bindings.** They run once per mount. In the render body it
  would send a request on every render.
- **Each call has its own answer.** Render `[product-page 1]` and `[product-page 2]` side by side,
  and each shows its own product.
- **The `:key` mounts a new `product-info` for each `id`**, because the bindings do not run again
  when the arguments change.
- `unsubscribe!` ends [live data](#show-live-data). It does nothing for a query, so you can write
  the `finally` everywhere.

If you move `defapi` into its own namespace, require that namespace at startup, so the
declaration runs before the first call. A missing declaration causes “Query, mutation or
subscription not found”.

### What does the view see?

| State of a query or a mutation | Value of `@product` |
| --- | --- |
| Waiting for the first answer | `nil` |
| Success | `{:success? true :data {:id "42" :name "Tea"}}` |
| The server has no such record | `{:success? true :data nil}` |
| Failure | `{:success? false :error {:message "…" :errors […]}}` |
| The server answered in part | The same failure, with that part under `:data` |
| A later refresh fails | The same failure, with the last good `:data` |

`:data` is the value of the query itself. You do not repeat its name.

| Key of `:error` | Value |
| --- | --- |
| `:message` | A text, always. It is the first message from the server, or a general one. |
| `:errors` | The list of GraphQL errors as the server sent it, with `:path` and `:extensions`. |
| `:status` | The HTTP status, when the request itself failed: `401`, `500`, `0` without a connection, or `-1` when no answer came in time. |

**An answer always comes.** After 10 seconds without one, the call fails with the status `-1`.
[`:timeout`](#write-a-spec) changes the time for one query.

## Write a spec

The last argument of `defapi` holds your queries. Each one is a vector: the name, a map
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
   [[:renameProduct {:fn-args [:id :ID! :name :String!] :timeout 30000}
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
| `:timeout` | No | `10000` | Milliseconds that `execute` and `raw-execute` wait for the answer. |

You call a query by your own name, so the third one above is `:related`. Use an alias to ask for
other fields of the same server query. To show two records, call the same query twice.

All three options belong to the query itself. Fields below it cannot have them. `defapi` throws
for that, and for an argument without a type. The message names the query and the field.

## Refresh, or ask for something else

Call `execute` with the handle instead of the names. The variable that your component already
holds then shows the new answer.

```clojure
(ns example.search
  (:require [bangmod.graphql-api.core :as graphql-api]
            [clojure.string :as str]
            [reagent.core :as r]))

(defn product-search []
  (r/with-let [found (graphql-api/execute :shop :search {:params {:text "tea"}})]
    (let [{:keys [data error]} @found]
      [:div
       [:input {:type          "search"
                :aria-label    "Search"
                :default-value "tea"
                :on-change     (fn [event]
                                 (let [text (str/trim (.. event -target -value))]
                                   (graphql-api/execute found {:params {:text text}})))}]
       [:button {:type "button" :on-click #(graphql-api/execute found)} "Refresh"]
       (when error [:p {:role "alert"} (:message error)])
       [:ul (for [{:keys [id name city]} data]
              ^{:key id} [:li (or name city)])]])))
```

- **The earlier answer stays until the new one is there.** Nothing flashes.
- **The latest call wins**, whichever order the answers arrive in. Typing quickly never ends with
  the result of an older text.
- Options that you leave out stay as they were, so `(graphql-api/execute found)` asks for the same
  text again. `:params` is replaced as a whole.
- A failed refresh keeps the last good `:data` beside the `:error`. After a call with other
  `:params` that fails, `:data` is gone, because it would belong to something else.
- **Pass the handle on to whoever has to refresh it**, for example a form in a child component.
  `(graphql-api/execute :shop :search)` with the names starts a new call with a new handle, which
  your component does not hold.

## Send a mutation

`raw-execute` sends one request and delivers the result of this request on a channel. The result
has the same shape as `@product` above.

```clojure
(ns example.mutation
  (:require [bangmod.graphql-api.core :as graphql-api]
            [clojure.core.async :as a]))

(defn rename!
  "A promise of nil for a success, else of a message."
  [id new-name]
  (js/Promise.
    (fn [resolve _]
      (a/take! (graphql-api/raw-execute :shop :renameProduct {:params {:id id :name new-name}})
               (fn [{:keys [error]}]
                 (resolve (:message error)))))))
```

Read the channel once, with `a/take!` or with `a/<!` inside a `go` block. It always delivers, at
the latest after the `:timeout`.

**A timeout does not tell whether the change was saved.** The status is `-1` then. The same goes
for a connection that was lost meanwhile. So let the user look before trying again.

### Submit a form

`rename!` returns what a [reagent-form](form.md) submission expects: a promise of `nil`, or of a
message.

```clojure
(ns example.rename-product
  (:require [bangmod.form.api :as form-api]
            [bangmod.form.core :as form]
            [bangmod.graphql-api.core :as graphql-api]
            [example.mutation :refer [rename!]]
            [reagent.core :as r]))

(defn rename-product [{:keys [id name on-saved]}]
  (r/with-let [f      (form/create-form :rename-product {:initial-values {:name name}})
               submit (form/create-form-submission f [_ {:keys [name]} dispatch]
                        (dispatch
                          (.then (rename! id name)
                                 (fn [message]
                                   (when-not message (on-saved))
                                   message))))]
    [:form {:on-submit submit}
     [:label "Name " [:input (form-api/register-field f :name {:id (str "name-" id)})]]
     (when-let [message (form-api/get-form-display-error f)]
       [:p {:role "alert"} message])
     [:button {:type "submit" :disabled (boolean (form-api/get-is-submitting f))} "Rename"]]))

(defn product-list []
  (r/with-let [products (graphql-api/execute :shop :products)]
    [:ul
     (for [{:keys [id] :as product} (:data @products)]
       ^{:key id}
       [:li (:name product)
        [rename-product (assoc product :on-saved #(graphql-api/execute products))]])]))
```

A mutation does not update your queries. Here the list hands the form a function that
[refreshes it](#refresh-or-ask-for-something-else). Data that a subscription follows needs
nothing, as the server pushes the change.

## Show live data

Subscriptions need a websocket. Add `:ws` to the options, and the subscriptions to the
spec.

```clojure
(ns example.shop-api
  (:require [bangmod.graphql-api.core :as graphql-api]
            [example.shop-spec :refer [shop-spec]]))

(graphql-api/defapi :shop
  {:http {:url "/graphql"}
   :ws   {:url "wss://shop.example.com/graphql"
          :supported-operations #{:subscribe}}}
  shop-spec)
```

Without `:supported-operations`, queries and mutations use the websocket too, and `:http`
is not used. The websocket opens with the first call that uses the API. If it never gets ready,
check [which protocol your server speaks](#websocket).

Then call `execute` in the component that shows the data, as for a query.

```clojure
(ns example.stock
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn stock-info [id]
  (r/with-let [stock (graphql-api/execute :shop :stock {:params {:productId id}})]
    (let [{:keys [data error connected? message-count]} @stock]
      (cond
        (pos? message-count) [:p (:quantity data) " in stock"
                              (when-not connected? " (reconnecting…)")]
        error                [:p {:role "alert"} (:message error)]
        :else                [:p "Loading…"]))
    (finally (graphql-api/unsubscribe! stock))))

(defn stock-level [id]
  ^{:key id} [stock-info id])
```

Render `[stock-level 1]` and `[stock-level 2]` side by side, and each follows its own product.

**The `finally` is what ends a subscription.** Without it the server goes on sending after the
component has gone. It ends only the one of this component, also when another page shows the
same product, and also after a reconnect or a change of user. A second `unsubscribe!` does nothing.

### What does a live view see?

The handle of a subscription derefs to a map from the start, so test `:message-count` and not
`nil?`. This is the value while the websocket is still opening:

```clojure
{:connected? false :data nil :message-count 0 :error nil}
```

- `:data` is the latest push. Each one replaces the one before, so let the server send the complete
  current state, and send it as soon as a subscription starts.
- `:message-count` counts the pushes with data, equal ones too. It tells “nothing yet” from a
  `:data` that is really `nil`. A reconnect does not reset it.
- `:error` is a map as [for a query](#what-does-the-view-see). It stands beside the last `:data`
  until the next good push.
- `:connected?` is true while the websocket works and the subscription runs. A lost connection is
  not an `:error`. The library [connects again](#after-a-lost-connection), and `:data` stays on the
  page meanwhile.

Calling `execute` with the handle asks the server for a new first push. With other `:params` it
replaces the subscription, and the handle starts empty.

`:on-message` and `:on-error` in `opts` call a function for each push. Use them for something
besides the view, such as a sound. Render from the handle.

### Live data outside a component

If no component owns the subscription, keep its handle so that you can end it.

```clojure
(ns example.watch
  (:require [bangmod.graphql-api.core :as graphql-api]))

(defonce watched (atom nil))

(defn stop-watching! []
  (graphql-api/unsubscribe! @watched)
  (reset! watched nil))

(defn watch-stock! [id on-empty]
  (stop-watching!)
  (reset! watched
          (graphql-api/subscribe :shop :stock
            {:params     {:productId id}
             :on-message (fn [{:keys [quantity]}]
                           (when (zero? quantity) (on-empty id)))})))
```

`subscribe` is `execute` for subscriptions only, and throws for a query. Call `stop-watching!` when
the user signs out.

**React Suspense and error boundaries.** `r/with-let` starts the subscription during render. If
React abandons that render before the component mounts, the `finally` may never run. Keep the
component that owns it mounted, and put a boundary around children that may suspend or throw.

## Auth

### A token in the variables

Many servers check a token for every call. Declare it in the spec as an argument named
`:accessToken`, as `:orders` does [above](#write-a-spec), and tell the library who is signed in.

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
  (r/with-let [orders (graphql-api/execute :shop :orders)]
    (let [{:keys [data error message-count]} @orders]
      (cond
        (pos? message-count) [:ul
                              (for [{:keys [id total]} data]
                                ^{:key id} [:li "Order " id ": " total])]
        error                [:p {:role "alert"} (:message error)]
        :else                [:p "Loading…"]))
    (finally (graphql-api/unsubscribe! orders))))

(defn app
  "The root component. Shows the pages of a user only while somebody is signed in."
  []
  (if-let [{:keys [user-id]} @session]
    ^{:key user-id} [:main [my-orders]]
    [:p "Please sign in."]))
```

Call `(init-auth!)` once at startup, before the first render. Its function is the *provider*.

**The library adds the token by itself**, to every call of a query whose spec has an `:accessToken`.
It reads the provider for each call, so a refresh carries the current token. Leave `:accessToken`
out of `:params`. One that you pass wins, but it is the old one when the handle is executed again.

**A new token reaches running subscriptions through `auth-changed!`.** It sends each one of the
current user that has an `:accessToken` again, once, with the token of the provider. The data stays
on the page meanwhile.

The provider also decides what a reconnect sends:

- For the same user, every subscription goes out with the current token, and the data stays.
- While the provider names no user, as before a sign-in, they go out too, but the data is emptied
  first. So return a `:user-id` as well as the token. `auth-changed!` needs it too.
- After a change of user, the old user's subscriptions are not sent again. A component that is
  still there then has `:data nil` and an `:error` that says so.

**Without a provider, `auth-changed!` does nothing.** Pass `:accessToken` in `:params` then. A
subscription keeps the token of its start, also after a reconnect.

### A token in the HTTP headers

Give `:impl` a function. It runs for every request, so the header always holds the current
token.

```clojure
(graphql-api/defapi :shop
  {:http {:url  "/graphql"
          :impl (fn []
                  {:headers {"Authorization" (str "Bearer " (:token @session))}})}}
  {:query [[:products [:_props :id :name]]]})
```

Write header names as strings. A keyword makes the request fail. When the server refuses a
request, `(:status error)` is `401`. The library neither refreshes the token nor asks again by
itself.

### Sign out

The safest way is to load a new page after the server has ended the session. That closes
the websocket and removes every answer.

```clojure
(defn sign-out! []
  (js/window.location.assign "/login"))
```

To stay on the page, do these two steps in this order.

```clojure
(defn sign-out-in-place! []
  ;; 1. The app shows the login page now. Every page unmounts, and its finally ends its
  ;;    subscriptions.
  (reset! session nil)
  ;; 2. Empty what is left, for example in a header that stays.
  (graphql-api/clear-cache!))
```

- Step 1 only works if your root component shows the pages of a signed-in user while
  `@session` is set, and nothing of them otherwise, as `app` does.
- **A component that follows live data needs its `finally`.** Without one the server goes
  on sending the user's data after the sign-out.
- Step 2 also drops answers that are still on their way. A component that stays on the page shows
  its loading state until you `execute` its handle again.
- Keep the user in the `:key`, as `app` does, and the next user starts with fresh components.
- If you use [answers by name](#one-answer-for-many-readers), there is
  [one more step](#sign-out-with-answers-by-name).
- The websocket stays open. If your server reads the user when the connection opens, from a
  cookie or from `:connection-init-payload`, only a new page changes that user.

## One answer for many readers

Usually one component calls `execute` and passes the handle or its data down. Sometimes that is
impractical, because the readers are far apart. Then one place loads, and many places read the
answer **by its name**.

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

`graphql-query`, `graphql-mutate` and `graphql-subscribe` take the variables as a map after the
name. `get-data-reaction` takes the API, the type (`:query`, `:mutation` or `:subscription`) and the
name. It sends nothing, and returns `nil` instead of a reaction for a name that the spec does not
have.

**These functions give you the server's answer as it is**, not in the shape of `execute`:

| State | Value of the reaction |
| --- | --- |
| No answer yet | `nil` |
| Success | `{:data {:notice {…}}}`, with the name of the query |
| Failure | `{:errors [{:message "…"}]}`, perhaps with `:data`. Over a websocket `:errors` can be a single map. |

- **Everybody who names a query shares one answer**, whatever the variables. It is the one that
  *arrived* last. Calls of `execute` neither read nor change it.
- `graphql-query` and `graphql-mutate` also return a channel with the answer to that call. It never
  delivers when the connection is lost, so wait with a timeout, or use `raw-execute`.
- They add no token. Pass `:accessToken` in the variables.
- **The callers of a shared subscription are not counted.** One `graphql-unsubscribe` ends it for
  everyone, even for a page that has just subscribed. So `notice-bar` has no `finally`, and the
  subscription stays open until the user [signs out](#sign-out-with-answers-by-name).
- **Never let two components subscribe to one name with different variables.** If both do it in
  their render body and read the answer, they take the subscription from each other on every
  render, forever. Use `execute`, or give each an id.

### An answer for each record

Pass `{:query-id …}` as the first argument to keep an answer under an id, beside the shared one.
Everybody who passes the same id reads it.

```clojure
(ns example.by-id
  (:require [bangmod.graphql-api.core :as graphql-api]
            [reagent.core :as r]))

(defn load-product! [id]
  (graphql-api/graphql-query {:query-id [:product id]} :shop :product {:id id}))

(defn product-name
  "Shows what load-product! has loaded. Sends nothing."
  [id]
  (r/with-let [product (graphql-api/get-data-reaction {:query-id [:product id]}
                                                      :shop :query :product)]
    [:span (get-in @product [:data :product :name] "…")]))

(defn shared-stock
  "However many of these show one product, the server gets one subscription."
  [id]
  (r/with-let [opts  {:query-id [:stock id]}
               _     (graphql-api/graphql-subscribe opts :shop :stock {:productId id})
               stock (graphql-api/get-data-reaction opts :shop :subscription :stock)]
    [:b (get-in @stock [:data :stock :quantity] "…")]
    (finally (graphql-api/graphql-unsubscribe opts :shop :stock))))
```

- **Put every variable except `:accessToken` into the id.** With a product and a warehouse, write
  `{:query-id [:stock product-id warehouse-id]}`. A caller with the same id and other variables
  replaces the subscription for all of them, and all show its data.
- Write a vector such as `[:stock id]` and not only `id`. A `nil` id means the shared answer.
- **`graphql-subscribe` with an id counts its callers.** Each call needs one `graphql-unsubscribe`
  with the same `opts`, and the last one ends the subscription and removes the answer. So
  subscribe in the `r/with-let` bindings and unsubscribe in `finally`, never in a render body or a
  handler.
- **The id of a query saves no request.** `graphql-query` sends one on every call. Its answer stays
  until `clear-cache!`, also when nothing shows it any more. Do not make ids from a search text.
- Give the readers a `:key` when their `id` can change.

### Read and refresh by name

| To… | Call |
| --- | --- |
| Ask the server for a new first push, and keep the old answer until it is there | `(graphql-api/resubscribe! opts :shop :stock)` |
| Run a function once, on the next push | `(graphql-api/on-next-push! opts :shop :stock 5000 f)` |
| See the variables that the answer belongs to | `(graphql-api/subscribed-variables opts :shop :stock)` |
| End a shared subscription and keep the last answer | `(graphql-api/graphql-unsubscribe :shop :notice)` |
| End a shared subscription and empty the answer | `(graphql-api/clear-subscription! :shop :notice)` |

Leave `opts` out of the first three calls for a shared answer. To refresh a query, call
`graphql-query` again.

- `on-next-push!` calls `f` with the push, or with `nil` after the 5000 ms. It also calls
  `f` with `nil` when something empties the answer first, such as new variables. So treat
  `nil` as “no push”, not as a timeout.
- **Do not call `clear-subscription!` for an id that is on the page.** It ends the subscription for
  all callers and forgets their number. A component that is still there stays empty. When it
  unmounts later, its `finally` can end the subscription of a new component with the same id.
  The calls of `execute` are not affected by any of this.

### Sign out with answers by name

End the shared subscriptions between the two steps of [`sign-out-in-place!`](#sign-out), because
they have no `finally`.

```clojure
(defn sign-out-by-name! []
  (reset! session nil)
  (graphql-api/clear-subscription! :shop :notice)
  (graphql-api/clear-cache!))
```

- **Sign one user out before the next one signs in**, so that the old pages are gone by then.
  Otherwise the new pages take over every subscription without a token that has the same name or
  id, and the next reconnect ends it.
- An answer of `graphql-query` that is still on its way arrives after the last step and is kept
  again. Show data that belongs to a user with `execute`, or load a new page.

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
server is down. Use `ws-ready-reaction` to see that. It does count a server that opens the
connection and then refuses it. The npm package `graphql-ws`, for example, closes with the code
4403. The library keeps trying in both cases.

### After a lost connection

The library connects again after 5 seconds, and keeps trying. It tries at once when the
browser is back online or when a hidden tab becomes visible.

Then it sends every subscription again, once. Their data stays on the page meanwhile.
Queries and mutations are not sent again. One that was on its way over the websocket fails after
its [`:timeout`](#write-a-spec).

### Your own retry policy

Turn off the library's timer with `disabled-auto-reconnect-timeout-ms` and call
`reconnect!` yourself. It does nothing while the connection works.

```clojure
(def retrying-ws
  {:url               "wss://shop.example.com/graphql"
   :reconnect-timeout graphql-api/disabled-auto-reconnect-timeout-ms})

(def waits [5000 10000 30000])

(defn keep-connected!
  "Call once at startup, for an API with retrying-ws as its :ws. Waits longer each time."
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
with an error. Neither disturbs anything. With [`"graphql-transport-ws"`](#websocket) the message
has no `id`, and the server answers it.

`stop-ping` ends the pings of one API, `start-ping` starts them again, and `ping-now` sends
one at once.

## re-frame

The library keeps its connections in the re-frame app-db, under `:re-graph`. **An event that
replaces the whole app-db removes them.** Requests then go to the address of the page, and
no answer is right. So run an event such as `:initialize-db` before the first call, and let
later events change only their own keys.

To read answers from app-db, call `(graphql-api/init)` once at startup. It copies the
[answers by name](#one-answer-for-many-readers) to these paths. What `execute` returns belongs to
its component and is not copied.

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

`(defapi api-name options spec)` takes these options. It only declares the API, so it can stand at
the top level of a namespace. The connection opens with the first call that uses the API. When
`defapi` runs again, as after a hot reload, it replaces the queries and keeps the connection. New
options need a reload of the page once the API is in use.

`make-api` takes the same arguments and opens the websocket at once. Call that one only once for each
API: a second call opens another websocket and leaves the first one open.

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
| `:sub-protocol` | No | `"graphql-ws"` | The [protocol that your server speaks](#websocket), this one or `"graphql-transport-ws"`. Needs a version later than 0.11.1. |
| `:supported-operations` | No | `#{:subscribe :query :mutate}` | What uses the websocket. The rest uses HTTP. |
| `:reconnect-timeout` | No | `5000` | Milliseconds to wait before connecting again. |
| `:connection-init-payload` | No | `{}` | A map that the server gets as the first message of every connection. It is read once, when the API opens. With `nil` there is no such message, but `"graphql-transport-ws"` requires it, so there it is sent without a payload. |

## API reference

All functions are in `bangmod.graphql-api.core`. `api` and `q` are keywords, the name of the
API and of the query. `opts` may be left out everywhere.

| Call | What it does and returns |
| --- | --- |
| `(defapi api options spec)` | Declares an API, see [Configure an API](#configure-an-api). Returns `nil`. |
| `(execute api q opts)` | Sends a query or a mutation, or starts a subscription. Returns a handle to deref. |
| `(execute handle opts)` | Does the same call again. Returns the handle. Does nothing after `unsubscribe!`. |
| `(raw-execute api q opts)` | Sends a query or a mutation. Returns a channel that delivers one result. |
| `(subscribe api q opts)` | `execute` for a subscription. |
| `(unsubscribe! handle)` | Ends the subscription of a handle. Does nothing for a query, for `nil`, or the second time. |
| `(clear-cache!)` | Empties the answers of all APIs, for a [sign-out](#sign-out). |
| `(set-auth-provider! f)` | `f` takes no arguments and returns `{:token … :user-id …}`. `nil` removes it. |
| `(auth-changed!)` | Tells the library that the token or the user has changed. |
| `(ws-ready-reaction api)`, `(last-close-reaction api)`, `(online-reaction)` | See [The connection](#the-connection). |
| `(reconnect! api)` | Connects now, unless the websocket works. |
| `disabled-auto-reconnect-timeout-ms` | A value for `:reconnect-timeout` that turns off the library's own timer. |
| `(start-ping api)`, `(stop-ping api)`, `(ping-now api)` | See [Pings](#pings). |
| `(init)` | Copies the answers by name to app-db, see [re-frame](#re-frame). |

Options of `execute`, `raw-execute` and `subscribe`:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:params` | For arguments that the server requires | | The variables, a map from argument name to value. |
| `:on-message` | No | | `(fn [data])`, called for each push with data. Subscriptions only. |
| `:on-error` | No | | `(fn [error])`, called with the `:error` map of a push. Subscriptions only. |
| `:type` | When the spec has the name under several types | | `:query`, `:mutation` or `:subscription`. |

For [one answer with many readers](#one-answer-for-many-readers):

| Call | What it does and returns |
| --- | --- |
| `(make-api api options spec)` | `defapi` that opens the websocket at once. Ignore what it returns. |
| `(graphql-query opts api q variables)` | Sends a query. Returns a channel that delivers one answer. |
| `(graphql-mutate opts api q variables)` | Sends a mutation. Returns the same kind of channel. |
| `(graphql-subscribe opts api q variables)` | Starts a subscription, or replaces it when the variables changed. With an id it adds a caller. |
| `(graphql-unsubscribe opts api q)` | With an id, takes one caller away. The last one ends the subscription and removes the answer. Without an id, ends the subscription and keeps its last answer. |
| `(get-data-reaction opts api type q)` | A reaction of the answer. |
| `(resubscribe! opts api q)` | Starts the subscription again with the same variables. Does nothing if it is not running. |
| `(subscribed-variables opts api q)` | The variables it runs with, or `nil`. |
| `(on-next-push! opts api q timeout-ms f)` | Calls `f` once, with the next push or with `nil`. |
| `(clear-subscription! opts api q)` | Ends the subscription for everyone, empties its answer and forgets its variables and callers. |

Here `opts` comes first and `variables` last, and both may be left out. `opts` has one option:

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:query-id` | No | The shared answer | Any value. The call then works with [the answer of this id](#an-answer-for-each-record). |

| Error | Thrown by | Cause |
| --- | --- | --- |
| `Query, mutation or subscription not found: product in API: shop` | `execute` | The spec has no such name, or the namespace with `defapi` is not loaded. |
| `Query or mutation not found: …` | `raw-execute` | The same. |
| `product in API: shop is declared as a query and subscription. Pass {:type :query} …` | `execute`, `raw-execute` | Two types have this name. Pass `:type`, or rename one with `:alias-of`. |
| `stock in API: shop is a subscription, not a query or mutation. Use execute for it.` | `raw-execute` | The function does not fit the type. `subscribe` has the same for a query. |
| `stock in API: shop is a subscription, and the API has no websocket. …` | `execute`, `subscribe` | The options have no `:ws`. |
| `Query not found: …`, `Mutation not found: …`, `Subscription not found: …` | `graphql-query`, `graphql-mutate`, `graphql-subscribe` | The spec has no such name under this type. |
| `graphql-api: the field :x of the query :y has :fn-args. …` | `defapi`, `make-api` | Only the query itself can take arguments. `:alias-of` and `:timeout` have the same. |
| `graphql-api: the query :y has an odd number of items in :fn-args, …` | `defapi`, `make-api` | An argument has no type. |

### If you know reagent-http-api

`defapi`, `execute`, `raw-execute`, `subscribe`, `unsubscribe!`, `:params`, `:success?`, `:data` and
`:error` mean the same as in [reagent-http-api](http-api.md). These points differ:

| Point | Here | Why |
| --- | --- | --- |
| Call again | `(execute handle)`, with the handle | Each call has an answer of its own, so that two components can show two records of one query. |
| A failure from `raw-execute` | In `:error`, not in `:data` | GraphQL can send part of the data beside its errors. |
| `:error` | Always a map with `:message` and `:errors` | The server sends a list of errors, for a push as well. |
| A lost connection | `:connected?` is false, and `:error` and `:on-error` stay quiet. There is no `:on-open`. | All subscriptions of an API share one websocket. Follow it with [`ws-ready-reaction`](#the-connection). |
| The token | Goes into the variables. The provider also names the user. | A subscription outlives its token, and a reconnect must know whose it was. |
| A `401` | No handler. Read `(:status error)`. | Most GraphQL servers report a refused token as an error of the query, each in its own way. |
| `get-data-reaction` and app-db | Do not show what `execute` gets | See [One answer for many readers](#one-answer-for-many-readers). |

## What the server needs

### HTTP

The library sends a `POST` with a JSON body, `{"query": …, "variables": …}`. The
answer needs the header `Content-Type: application/json`. With another type, such as
`application/graphql-response+json`, you get the text instead of the data. If your server
prefers that one, ask for JSON with `:impl {:headers {"Accept" "application/json"}}`.

### Websocket

There are two protocols for GraphQL over a websocket, and the API has to use the one that your
server speaks. Without `:sub-protocol` it is the older one. This chooses the newer one:

```clojure
(def newer-ws
  {:url          "wss://shop.example.com/graphql"
   :sub-protocol "graphql-transport-ws"})
```

| `:sub-protocol` | Servers that speak it |
| --- | --- |
| `"graphql-ws"`, the default | Those with the npm package `subscriptions-transport-ws`, and [gqlgen](https://gqlgen.com/recipes/subscriptions/) |
| `"graphql-transport-ws"` | Those with the npm package [`graphql-ws`](https://github.com/enisdenjo/graphql-ws), as [Apollo Server](https://www.apollographql.com/docs/apollo-server/data/subscriptions) and [GraphQL Yoga](https://the-guild.dev/graphql/yoga-server/docs/features/subscriptions) use it, [Spring for GraphQL](https://docs.spring.io/spring-graphql/reference/transports.html), and gqlgen |

- **The names are misleading.** The npm package `graphql-ws` does not speak `graphql-ws`. It
  speaks `graphql-transport-ws`.
- To find out which one your server speaks, look in its documentation for one of the two
  packages, or for the name of the subprotocol. Or try both.
- With the wrong one `ws-ready-reaction` stays `false`. Either the server refuses the connection,
  and the browser's console says `Sent non-empty 'Sec-WebSocket-Protocol' header but no response
  was received`. Or it accepts it and closes it at once, as `subscriptions-transport-ws` can do with
  the code 1002.
- The option needs a version later than 0.11.1. In 0.11.1 it connects, but the messages are still
  the older ones, and the server closes the connection with the code 4400.
