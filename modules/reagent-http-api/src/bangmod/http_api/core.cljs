(ns bangmod.http-api.core
  (:require [bangmod.http-api.internal :as internal]
            [bangmod.http-api.retry :as retry]
            [bangmod.http-api.re-frame :as re-frame-integration]))

(defn defapi
  "Define an HTTP REST API.
   
   api-name       - keyword identifying this API (e.g. :leave, :user)
   options        - map of API-level options:
                      :base-url - base URL prefix for all endpoints
   endpoints-spec - map of endpoint-name -> endpoint-spec:
                      :method          - :get (default), :post, :put, :patch, :delete, or
                                         :sse
                                         (:sse endpoints are opened with `execute` or
                                          `subscribe`; `raw-execute` refuses them;
                                          :request-format, :response-format and :timeout
                                          do not apply)
                      :uri             - URI path (supports :param placeholders)
                      :request-format  - :json, :url, :transit, :raw; required for every
                                         method but :get, unless the call passes :body
                      :response-format - :json (default), :text, :transit, :raw
                      :timeout         - timeout in ms (default: 10000)
                      :with-credentials - true to send cookies on cross-origin requests
   
   Example:
     (defapi :leave
       {:base-url \"https://api.example.com\"}
       {:all-leaves   {:method :get
                       :uri    \"/api/leaves\"
                       :response-format :json}
        :create-leave {:method :post
                       :uri    \"/api/leaves\"
                       :request-format :json
                       :response-format :json}})"
  [api-name options endpoints-spec]
  (internal/defapi api-name options endpoints-spec))

(defn get-data-reaction
  "Get a reagent reaction for an endpoint's stored slot, without firing anything: for a
   component that renders an endpoint another component `execute`s.

   Request endpoint: the slot holds the answer to the latest request sent to this endpoint
   (by `execute` or `raw-execute`, from anywhere). An answer to an earlier request never
   replaces it, whether it arrives before or after the latest one's; while the latest
   request is in flight the slot keeps its previous value.

   `:sse` endpoint: the slot shows the newest stream still open on it, and is nil when none
   is. Opening a second stream on the endpoint replaces what the slot shows, so with several
   open at once read each one's own handle.

   Throws if the endpoint was never declared — dereferencing the nil would otherwise fail far
   away with no name attached."
  [api-name endpoint-name]
  (or (get-in @internal/a-reactions [api-name endpoint-name])
      (throw (ex-info (str "No reaction for " (name api-name) "/" (name endpoint-name)
                           " — was it declared with defapi?")
                      {:api-name api-name :endpoint-name endpoint-name}))))

(defn raw-execute
  "Execute an HTTP API call. Returns a core.async channel with the result.
   
   api-name      - keyword identifying the API (as defined in defapi)
   endpoint-name - keyword identifying the endpoint
   opts          - optional map:
                     :path-params - map for URI :param replacement
                     :params      - query/body params
                     :body        - a prebuilt body sent as-is (a js/FormData for multipart);
                                    wins over :params and the endpoint's :request-format
                     :headers     - additional headers (e.g. {:authorization \"Bearer ...\"})
   
   Result channel receives a map: {:success? bool, :data response-data}

   The returned channel always delivers this request's own result, even when a later
   request has superseded it for the slot.

   The reaction / re-frame slot for the endpoint holds the answer to the latest request sent
   to it; this request's answer is written there only if no later request to the endpoint
   has been sent since. The slot keeps its last successful :data across failures — a failed
   latest call sets :success? false and puts the failure under :error there, so a UI bound
   to `get-data-reaction` / `execute` does not go blank because one refresh failed.
   
   Examples:
     (a/<! (raw-execute :leave :all-leaves))
     (a/<! (raw-execute :leave :create-leave {:params {:start-date \"2026-01-01\"}}))
     (a/<! (raw-execute :leave :update-leave {:path-params {:id 123}
                                              :params {:status \"approved\"}
                                              :headers {:authorization \"Bearer token\"}}))"
  ([api-name endpoint-name]
   (internal/execute api-name endpoint-name {}))
  ([api-name endpoint-name opts]
   (internal/execute api-name endpoint-name opts)))

(defn execute
  "Fire an endpoint and return something to deref for its latest value — `raw-execute` plus
   `get-data-reaction` in one step for a request, `subscribe` for an `:sse` endpoint. Either
   way `(:data @x)` is the latest body/frame, for the common case of a component that
   loads on mount and renders whatever the endpoint currently holds:

     (defn my-info []
       (r/with-let [info (http-api/execute :api :myinfo)]   ; fires once, here
         [:div (:name (:data @info))]
         (finally (http-api/unsubscribe! info))))           ; no-op unless :sse

   Request endpoint: returns the endpoint's reaction over its shared slot — nil until the
   endpoint's first response ever, then {:success? true :data <body>}, and after a failure
   the same map with :success? false and :error <cljs-ajax error map> merged in (the last
   good :data survives). The slot holds the answer to the latest request sent to this endpoint — this call's, until
   another call against the same endpoint is sent. An answer to an earlier request never
   replaces it, whichever order the answers arrive in. `opts` as for `raw-execute`.

   `:sse` endpoint: opens the stream and returns the subscription handle, which derefs to
   {:sse? true :connected? bool :data <latest frame> :message-count n :error msg-or-nil}
   from the start, so check `(:data @x)`, not `@x`. That is this stream's own state: `:data`
   is nil until its first frame, whatever other streams on the endpoint have received.
   `opts` as for `subscribe`. The handle must reach `unsubscribe!` when the component
   unmounts.

   Use `raw-execute` when you need one specific request's result as a value (a go block, a
   callback, an error branch)."
  ([api-name endpoint-name]
   (execute api-name endpoint-name {}))
  ([api-name endpoint-name opts]
   (if (= :sse (get-in @internal/api-specs [api-name endpoint-name :method]))
     (internal/subscribe api-name endpoint-name opts)
     (do (raw-execute api-name endpoint-name opts)
         (get-data-reaction api-name endpoint-name)))))

(defn subscribe
  "Open a live subscription to an endpoint declared `:method :sse`. Returns a handle for
   `unsubscribe!`; deref it for this stream's own state
   ({:sse? true :connected? bool :data <latest frame> :message-count n :error msg-or-nil}).
   To render a stream, deref the handle; the callbacks are for doing something besides.

   opts:
     :path-params - map for URI :param replacement
     :params      - extra query params (the stream is authenticated like a request, through
                    the token injector: by default the `Authorization: Bearer` header, not
                    the URL)
     :on-open     - 0-arg fn, called on EVERY (re)connection including the first, before
                    any of its frames
     :on-message  - 1-arg fn receiving the parsed `data` of one frame, after the handle
                    already derefs to it
     :on-error    - 1-arg fn receiving a message: \"HTTP <status>\", \"connection lost\"
                    or \"unauthorized\"
     :events      - the named SSE event types to deliver (default [\"changed\"], which a
                    list you pass replaces). Unnamed frames always arrive; a frame the server
                    sends with an `event:` name is delivered only if that name is listed.

   Example:
     (subscribe :account :changes {:on-error #(js/console.warn \"account stream:\" %)})"
  ([api-name endpoint-name] (internal/subscribe api-name endpoint-name {}))
  ([api-name endpoint-name opts] (internal/subscribe api-name endpoint-name opts)))

(defn unsubscribe!
  "Close a subscription opened with `subscribe` (or `execute` on an `:sse` endpoint) and
   cancel any pending reconnect. The endpoint's slot falls back to the newest stream still
   open on it, or to nil. A no-op on anything else — a plain-request reaction, nil — so a
   component can pass whatever `execute` returned."
  [handle]
  (internal/unsubscribe! handle))

(defn set-auth-token-provider!
  "Register a 0-arg fn returning the current access token (or nil). Whenever it returns
   one, the token injector (default: `Authorization: Bearer <token>`, unless the call set
   its own :authorization header) puts it on the request. Read fresh for every attempt,
   so a retry after a token reload — or a stream's re-open — carries the new token. SSE
   streams are authenticated the same way, through the same injector."
  [f]
  (internal/set-auth-token-provider! f))

(defn set-auth-token-injector!
  "Register how the token from `set-auth-token-provider!` goes onto a request:
   `(fn [request token] -> request)`, over the finished cljs-ajax request map
   (:uri :method :params :headers ...), called only when the provider returned a token.
   SSE streams go through it too: their request map is {:uri :method :params :headers
   :with-credentials}, and the stream is opened with whatever the injector returns.
   The default is `bangmod.http-api.auth/bearer-injector`; pass nil to restore it.

     ;; token as a custom header
     (set-auth-token-injector! (fn [req token] (assoc-in req [:headers :x-api-key] token)))
     ;; token as a query param (:get and :sse only: elsewhere :params is the body)
     (set-auth-token-injector! (fn [req token] (assoc-in req [:params :api_key] token)))"
  [f]
  (internal/set-auth-token-injector! f))

(defn set-token-stale-handler!
  "Register a 0-arg fn returning a channel, called when the server refuses a request's token
   as `token-stale` (a 401 carrying `reason: \"token-stale\"`). The request is retried once
   after it completes, rebuilt so the reloaded token is used. Concurrent stale requests park
   on ONE reload, so the channel must deliver or close even when the reload fails, and `f`
   must not throw. Without a handler registered, such a 401 is returned unchanged.
   An SSE stream refused as `token-stale` — a 401 when opening, or a `reconnect` frame
   with that reason — reloads through the same handler, then re-opens; without a handler it
   re-opens with the same token, on the backoff."
  [f]
  (retry/set-token-stale-handler! f))

(defn set-unauthorized-handler!
  "Register a 1-arg fn called with the failed result when a request comes back 401 for any
   reason other than `token-stale` — the session is over, not merely out of date. It runs
   once per such response, beside delivering the result to the caller (whose error branch
   still runs), so routing a lapsed session to re-authentication lives in one place instead
   of in every loader. Typically: forget the token, remember the route, navigate to login.
   Without a handler registered such a 401 is returned unchanged. An SSE stream refused
   with such a 401 calls it the same way, once, and is not re-opened."
  [f]
  (retry/set-unauthorized-handler! f))

(defn init
  "Initialize HTTP API module. Sets up re-frame integration to sync
   response data into re-frame db at [:_http-api :data]."
  []
  (re-frame-integration/integrate {:data-atom internal/a-data}))
