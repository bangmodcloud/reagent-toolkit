# Declare a GraphQL API and write its spec

Aliases: `graphql-api` = `bangmod.graphql-api.core`.

Declare the queries, mutations and subscriptions of a server once, as data, with
`graphql-api/defapi`. Every other file of this folder needs this declaration.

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
   :mutation     [[:renameProject {:fn-args [:id :ID! :name :String!] :timeout 30000}
                   [:_props :id :name]]]
   :subscription [[:projectChanged {:fn-args [:id :ID!]}
                   [:_props :id :name]]
                  [:notice [:_props :id :text]]]})

(graphql-api/defapi :work
  {:http {:url "/graphql"}
   :ws   {:url (str "wss://" js/window.location.host "/graphql")
          :supported-operations #{:subscribe}}}
  work-spec)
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
| `:timeout` | No | `10000` | Milliseconds that `execute` and `raw-execute` wait for the answer. |

## Options of `defapi`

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
| `:sub-protocol` | No | `"graphql-ws"` | The protocol that the server speaks, this one or `"graphql-transport-ws"`. Needs a version later than 0.11.1. |
| `:supported-operations` | No | `#{:subscribe :query :mutate}` | What goes over the websocket. The rest goes over HTTP. |
| `:reconnect-timeout` | No | `5000` | Milliseconds until it connects again. |
| `:connection-init-payload` | No | `{}` | Map sent first on every connection. Read once, when the websocket opens. `nil` sends none, or with `"graphql-transport-ws"` the message without a payload. |

## Rules

- **Needs 0.11.1 or later**, see [../setup.md](../setup.md).
- **Put `defapi` at the top level of a namespace, and require that namespace from the startup
  namespace.** Views name the API by keyword, so nothing else loads it. Without it a call throws
  `Query, mutation or subscription not found: projects in API: work`.
- The websocket opens with the first call that uses the API. A hot reload replaces the queries and
  keeps the connection. New options need a reload of the page.
- **The connection lives in the re-frame app-db, at `:re-graph`.** An event that returns a new db,
  such as the usual `:initialize-db`, deletes it. Dispatch such an event before the first call, and
  let every later event keep the keys it does not own. Without the key no error is raised: requests
  go to the address of the page and deliver its HTML.
- **The library is built on re-graph and drives it itself.** Do not call `re-graph.core` functions
  such as `re-init` for an API declared with `defapi` or `make-api`. `re-init` sends a second
  `connection_init`, and with `"graphql-transport-ws"` the server closes the connection for that.
- **Only the query itself takes options.** `:fn-args`, `:alias-of` or `:timeout` on a field below it
  makes `defapi` throw. For a field that needs arguments, declare a query of its own if the server
  has one.
- Give every argument a type. `[:id :ID! :name]` throws
  `… has an odd number of items in :fn-args`.
- Write names as the server spells them, in camelCase: `:renameProject`, not `:rename-project`. A
  hyphen is a syntax error in GraphQL, which only the server reports.
- Ask for the `:id` of everything that gets a React key.
- Use `:alias-of` to ask for other fields of the same server query. To show two records at the same
  time, declare the query once and call it twice.
- Without `:supported-operations`, queries and mutations use the websocket too, and one that is on
  its way when the connection drops fails after its `:timeout`. `#{:subscribe}` keeps them on HTTP.
- **Header names are strings**, `{"X-Tenant" "7"}`. With a keyword the request is never sent, and
  the call fails after its `:timeout`.
- With `:with-credentials?` true, a server on another host must name the page's origin in its CORS
  headers and allow credentials. `*` is refused by the browser. Set it to false if no cookie is
  needed.
- **Set `:sub-protocol` to the protocol of the server.** The default `"graphql-ws"` is the older one,
  of the npm package `subscriptions-transport-ws`. The npm package `graphql-ws` speaks the other one,
  `"graphql-transport-ws"`, and so does Spring for GraphQL. With the wrong one the websocket never
  becomes ready.
- `:sub-protocol` needs a version later than 0.11.1. In 0.11.1 it connects but sends the older
  messages, and the server closes with the code 4400.
- The HTTP answer must have the type `application/json`. For a server that prefers
  `application/graphql-response+json`, set `:impl {:headers {"Accept" "application/json"}}`.
  Otherwise every call fails with `The server did not send a GraphQL answer.`

## Check

- The network tab shows the query text you expect, and one websocket after a hot reload.
- Compile and test with the consuming project's own build.
