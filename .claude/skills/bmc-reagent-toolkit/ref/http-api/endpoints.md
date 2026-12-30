# Declare endpoints and pass call options

Aliases: `http` = `bangmod.http-api.core`, `r` = `reagent.core`.

How to declare endpoints with `http/defapi`, what each endpoint key and call option does, how
params reach the server and how to upload a file. Read it before adding an endpoint, and when a
request goes out with the wrong URL or body.

```clojure
(http/defapi :projects {:base-url "/api"}
  {:list    {:uri "/projects"}
   :detail  {:method :get    :uri "/projects/:id"}
   :changes {:method :sse    :uri "/projects/:id/events"}
   :create  {:method :post   :uri "/projects"     :request-format :json}
   :rename  {:method :patch  :uri "/projects/:id" :request-format :json}
   :remove  {:method :delete :uri "/projects/:id" :request-format :json}
   :import  {:method :post   :uri "/projects/import?dry-run=:dry" :request-format :json}
   :report  {:uri "/projects/:id/report" :response-format :text :timeout 60000}
   :attach  {:method :post   :uri "/projects/:id/files"}})

;; GET /api/projects?status=open&tag=a&tag=b
(defn open-projects []
  (r/with-let [projects (http/execute :projects :list {:params {:status :open :tag ["a" "b"]}})]
    [:ul (for [{:keys [id name]} (:data @projects)]
           ^{:key id} [:li name])]))

;; PATCH /api/projects/7%2F8 with the JSON body {"name":"Atlas"}
(defn rename-example! []
  (http/raw-execute :projects :rename {:path-params {:id "7/8"} :params {:name "Atlas"}}))

;; POST /api/projects/import?dry-run=true with the JSON body {"rows":[…]}
(defn check-import! [rows]
  (http/raw-execute :projects :import {:path-params {:dry true} :params {:rows rows}}))

;; POST /api/projects/42/files as multipart. The browser writes Content-Type and its boundary.
(defn attach! [id file]
  (http/raw-execute :projects :attach
    {:path-params {:id id}
     :headers     {:x-request-id (str (random-uuid))}
     :body        (doto (js/FormData.) (.append "file" file))}))
```

`(http/defapi api options endpoints)` takes keywords for `api` and for the endpoint names.
`options` reads one key, `:base-url`, default `""`. Each endpoint takes these keys.

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:uri` | Yes | | Path, appended to `:base-url` as is. `:id` marks a placeholder. Not checked: without it the request goes to `:base-url` itself. |
| `:method` | No | `:get` | `:get`, `:post`, `:put`, `:patch`, `:delete` or `:sse`. |
| `:request-format` | For `:post`, `:put`, `:patch` and `:delete`, unless the call passes `:body` | | `:json`, `:url`, `:transit` or `:raw`. `:raw` sends `:params` as it is, as `text/plain`. |
| `:response-format` | No | `:json` | `:json` with keyword keys, `:text`, `:transit` or `:raw`. `:raw` gives a string, not a Blob. |
| `:timeout` | No | `10000` | Milliseconds. A timeout is the failure `{:status -1 :failure :timeout}`. |
| `:with-credentials` | No | `false` | `true` sends cookies cross-origin. Works for streams too. |

Options of one call, the `opts` of `execute` and `raw-execute`. A stream takes the first two and
its own options, see [sse-view.md](sse-view.md).

| Option | Required | Default | What it takes |
| --- | --- | --- | --- |
| `:path-params` | No | | Map that fills the placeholders, percent-encoded. |
| `:params` | No | | Map. The query for GET and SSE, the body for other methods. |
| `:headers` | No | | HTTP only. Map with keyword keys, for example `{:x-request-id "…"}`. |
| `:body` | No | | HTTP only. A prebuilt body such as a `js/FormData`. It replaces `:params` and `:request-format`. |

## Rules

- `defapi` is a function that runs when its namespace loads. Require that namespace from the
  startup namespace. Otherwise the first call throws `Endpoint not found: detail in API: projects`.
- Hot reload keeps removed endpoints until a full reload. A renamed endpoint still answers to its
  old name in the running page and throws after the reload.
- `:_options` is a reserved endpoint name. `defapi` throws
  `:_options is a reserved name and cannot be used as an endpoint`.
- A second `defapi` for the same API name adds its endpoints and replaces the `:base-url`.
- `:base-url` and `:uri` are joined as they are. Put the joining slash on one side only.
- **`:uri` is not checked.** An endpoint without it sends its request to `:base-url` itself, with
  no error.
- **Every method but GET throws without `:request-format`, even a DELETE with no body**, unless
  the call passes `:body`. `execute` and `raw-execute` throw
  `["unrecognized request format: " nil]` at the call.
- A missing path param is **not an error**: the URL keeps the literal `:id`. Nil becomes an empty
  segment. Check the ID before the call.
- **A write without `:params` still sends a body**: `null` with `:json`, `=null` with `:url`. Pass
  `:params {}` if the server wants an object. For an empty body use `:request-format :raw` and
  pass no `:params`. That sends nothing, as `text/plain`.
- On a write `:params` is the body. For a query string, put a placeholder in the URI, as `:import`
  does.
- GET sends `{:tag ["a" "b"]}` as `tag=a&tag=b`, a keyword by its name, and a nil value as the text
  `null`. Remove nil entries.
- **SSE does not do that.** It sends each value in its printed form, `[1 2]` or `:open`. Give
  streams strings, numbers or booleans.
- SSE uses GET and ignores `:request-format`, `:response-format`, `:timeout`, `:headers` and
  `:body`.
- With `:json`, an empty 200 is a failure. Have the server answer 204, or use
  `:response-format :text`.
- `:response-format :raw` gives a string, not a Blob.
- A request that takes longer than `:timeout`, 10 seconds by default, fails with
  `{:status -1 :failure :timeout}`. Raise it on a slow endpoint, as `:report` does.
- `:body` replaces `:params` and `:request-format`. A call that passes `:body` and `:params` sends
  only the `:body`.
- For a multipart upload do not set Content-Type. The browser adds the boundary.
- The token header is added by the auth hooks, see [auth.md](auth.md). A call's own
  `:headers {:authorization "…"}` wins over it.
- The endpoint **name** is the unit of sharing. Every reaction that `execute` returned for a name
  follows every later request to that name, whatever the params. Two names with the same `:uri` do
  not affect each other, so give a second use of one URL its own name.
- A GET and a stream can share a URI if the server chooses by the `Accept` header. Give them two
  names.
