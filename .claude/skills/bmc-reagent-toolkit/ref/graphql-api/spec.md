# Create a GraphQL API and write its spec

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Declare the queries, mutations and subscriptions of a server once, as data, and connect to it with
one `graphql-api/make-api` at startup. Every other file of this folder needs this call.

```clojure
(def work-spec
  {:query        [[:projects [:_props :id :name]]
                  [:project {:fn-args [:id :ID!]}
                   [:_props :id :name]
                   [:owner
                    [:_props :name]
                    [:team [:_props :name]]]]
                  [:projectOwner {:fn-args [:id :ID!] :alias-of :project}
                   [:owner [:_props :name]]]
                  [:search {:fn-args [:text :String! :kinds "[Kind!]"]}
                   [:_on :Project [:_props :id :name]]
                   [:_on :Person [:_props :id :email]]]
                  [:serverVersion]]
   :mutation     [[:renameProject {:fn-args [:id :ID! :name :String!]}
                   [:_props :id :name]]]
   :subscription [[:projectChanged {:fn-args [:id :ID!]}
                   [:_props :id :name]]
                  [:notice [:_props :id :text]]]})

(defn init-api!
  "Call once at startup, before the first render."
  []
  (graphql-api/make-api :work
    {:http {:url "/graphql"}
     :ws   {:url (str "wss://" js/window.location.host "/graphql")
            :supported-operations #{:subscribe}}}
    work-spec))
```

The spec asks for these texts, among others. The name of a query is the operation name too.

```text
query project($id: ID!) { project(id: $id){ id name owner { name team { name } } } }
query projects { projects { id name } }
query projectOwner($id: ID!) { projectOwner: project(id: $id){ owner { name } } }
```

## One query

A vector: the name, an optional map of options, then the fields.

| Form | Meaning |
| --- | --- |
| `[:_props :id :name]` | Fields that have no fields of their own. |
| `[:owner …]` | A field with fields of its own, at any depth. |
| `[:_on :Project …]` | An inline fragment, `... on Project`, for a union or an interface. |

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:fn-args` | No | | Name and GraphQL type of each argument in turn. A list type is a string: `"[ID!]!"`. |
| `:alias-of` | No | | The server's name, when the query has another name here. |

## Options of `make-api`

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:http` | No | | Map with `:url` and `:impl`. |
| `:ws` | For subscriptions | | Map with the `:ws` keys below. Without it only HTTP is used. |
| `:ping-interval-seconds` | No | `60` | Seconds between two pings on the websocket. 0 or less sends none. |

| Key of `:http` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:url` | No | `/graphql` on the page's host | Address of the `POST`. |
| `:impl` | No | | Request options: `:headers` with string keys, `:timeout` in ms, `:with-credentials?`, which is true by default. Or a function without arguments that returns them, called for every request. |

| Key of `:ws` | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:url` | No | `/graphql-ws` on the page's host | Address, starting with `wss://` or `ws://`. |
| `:supported-operations` | No | `#{:subscribe :query :mutate}` | What goes over the websocket. The rest goes over HTTP. |
| `:reconnect-timeout` | No | `5000` | Milliseconds until it connects again. |
| `:connection-init-payload` | No | `{}` | Map sent first on every connection. Read once, at `make-api`. |

## Rules

- **Needs a version of the toolkit later than 0.11.0**, see [../setup.md](../setup.md).
- **Call `make-api` in the startup function, once for each API.** It is not like `http/defapi`: at
  the top level of a namespace, or in a `^:dev/after-load` function, every hot reload would open
  one more websocket and leave the old one open. After a change of the spec, reload the page.
- **Call it before the first render.** Until then `get-data-reaction` returns nil, so a view that
  derefs it throws `No protocol method IDeref.-deref defined for type null`, and a query throws
  `Query not found: projects in API: work`.
- **The connection lives in the re-frame app-db, at `:re-graph`.** An event that returns a new db,
  such as the usual `:initialize-db`, deletes it. Dispatch such an event before `make-api`, and let
  every later event keep the keys it does not own. Without the key no error is raised: requests go
  to the address of the page and deliver its HTML.
- **Only the query itself takes options.** `:fn-args` or `:alias-of` on a field below it makes
  `make-api` throw. For a field that needs arguments, declare a query of its own if the server
  has one.
- Give every argument a type. `[:id :ID! :name]` throws
  `… has an odd number of items in :fn-args`.
- Write names as the server spells them, in camelCase: `:renameProject`, not `:rename-project`. A
  hyphen is a syntax error in GraphQL, which only the server reports.
- Ask for the `:id` of everything that gets a React key.
- **The answer uses the name from the spec**, also with `:alias-of`: `(:projectOwner data)`. Use an
  alias to ask for other fields of the same server query. To show two records at the same time,
  declare the query once and pass `:query-id`, see [subscription.md](subscription.md).
- Without `:supported-operations`, queries and mutations use the websocket too. One that is on its
  way when the connection drops is never answered. `#{:subscribe}` keeps them on HTTP.
- **Header names are strings**, `{"X-Tenant" "7"}`. With a keyword the request is never sent, and
  its channel never delivers.
- With `:with-credentials?` true, a server on another host must name the page's origin in its CORS
  headers and allow credentials. `*` is refused by the browser. Set it to false if no cookie is
  needed.
- The server must speak the older `graphql-ws` subprotocol, that of `subscriptions-transport-ws`.
  With one that knows only `graphql-transport-ws` the connection never becomes ready.
- The HTTP answer must have the type `application/json`. For a server that prefers
  `application/graphql-response+json`, set `:impl {:headers {"Accept" "application/json"}}`.
  Otherwise the answer is a string and every `(:data answer)` is nil.

## Check

- The network tab shows the query text you expect, and one websocket after a hot reload.
- Compile and test with the consuming project's own build.
