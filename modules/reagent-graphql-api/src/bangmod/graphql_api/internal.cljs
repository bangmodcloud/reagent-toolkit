(ns bangmod.graphql-api.internal
  (:require [bangmod.graphql-api.call :as call]
            [bangmod.graphql-api.query :as query]
            [bangmod.graphql-api.slot :as slot]
            [clojure.core.async :as a]
            [re-frame.core :as rf]
            [re-frame.db :as rf-db]
            [re-graph.core :as re-graph]
            [re-graph.internals :as re-graph-internals]
            [reagent.core :as r]
            [reagent.ratom :as ratom]))

;; defonce: a hot reload must not wipe registered APIs or the data components are already
;; subscribed to.
(defonce api-queries (atom {}))
;; The same path -> what `query/call-options` says about the query.
(defonce ^:private a-call-options (atom {}))
;; [api-name query-type query-name] -> the latest response. Public on purpose: an app may write
;; to it, for example to forget the result of a mutation.
(defonce a-data (r/atom {}))
(defonce a-reactions (r/atom {}))

;; Every API with a websocket, added by `make-api`. The watches below act on all of them.
(defonce ws-api-names (atom #{}))

;; api-name -> {:options … :opened? true once its connection was made}. `make-api` makes it at once,
;; and the first use of an API that `defapi` has declared does.
(defonce ^:private a-apis (atom {}))

;; ===== auth =====

;; Optional provider fn returning {:token :user-id}, both possibly nil.
(defonce auth-provider (atom nil))

(defn set-auth-provider! [f]
  (reset! auth-provider f)
  nil)

(defn- current-auth
  "What the provider returns now, or nil when the app has not registered one."
  []
  (when-let [provider @auth-provider]
    (or (provider) {})))

;; ===== queries =====

(def make-query
  "Query name -> query string: `(make-query query-type specs)`."
  query/query-strings)

(defn make-reaction
  [api-name]
  (doseq [query-type [:query :mutation :subscription]
          query-name (keys (get-in @api-queries [api-name query-type]))]
    (swap! a-reactions assoc-in [api-name query-type query-name]
           (ratom/make-reaction
             (fn [] (get-in @a-data [api-name query-type query-name]))))))

;; ===== ping =====
;; re-graph sends nothing on an idle websocket, so proxies and gateways are free to drop a
;; connection that only has long-lived subscriptions on it. Each API therefore sends a `ping`
;; message on an interval. re-graph ignores a `pong` or any other type it does not know, so this
;; keeps the connection in use and does not tell whether it is alive.

;; A server that does not know the type may answer with an error for this id. Without an id
;; re-graph throws on that answer and drops the messages that wait behind it. With one it finds no
;; subscription and ignores it. No subscription can have this id: the ones made here end in "#"
;; and a number, and re-graph's own are letters and digits only.
;; graphql-transport-ws has a ping of its own, without an id, and every server answers it. Some
;; close the connection for a field that they do not expect.
(def ^:private ping-message {:id "keep-alive-ping" :type "ping"})

(def default-ping-interval-seconds 60)

(defonce ^:private a-ping-intervals (atom {}))
(defonce ^:private a-ping-timers (atom {}))

(rf/reg-event-fx
  ::send-ping
  ;; re-graph's interceptors scope `db` down to [:re-graph <instance-id>]
  (re-graph-internals/interceptors)
  (fn [{:keys [db]} _]
    (let [ws (get-in db [:ws :connection])]
      ;; The socket's own readyState, not re-graph's :ready?, which turns false only once its
      ;; close event has been dispatched and processed. A ping in between would be sent into a
      ;; closing socket and throw, and an exception here drops whatever else is waiting in
      ;; re-frame's queue, the reconnect included.
      (when (and ws (= (.-readyState ws) js/WebSocket.OPEN))
        {::re-graph-internals/send-ws [ws (cond-> ping-message
                                            (re-graph-internals/transport-ws? db) (dissoc :id))]}))))

(defn stop-ping!
  [api-name]
  (when-let [timer-id (get @a-ping-timers api-name)]
    (js/clearInterval timer-id)
    (swap! a-ping-timers dissoc api-name))
  nil)

(defn ping-now!
  [api-name]
  (rf/dispatch [::send-ping {:instance-id api-name}]))

(defn start-ping!
  "Returns the timer id, or nil when pinging is turned off for this API."
  [api-name]
  (stop-ping! api-name)
  (let [seconds (get @a-ping-intervals api-name default-ping-interval-seconds)]
    (when (pos? seconds)
      (let [timer-id (js/setInterval #(ping-now! api-name) (* 1000 seconds))]
        (swap! a-ping-timers assoc api-name timer-id)
        timer-id))))

;; ===== connection =====

(defn- ready? [db api-name]
  (get-in db [:re-graph api-name :ws :ready?]))

(defn ws-ready-reaction
  [api-name]
  (ratom/make-reaction (fn [] (ready? @rf-db/app-db api-name))))

(defn reconnect!
  [api-name]
  (rf/dispatch [::re-graph-internals/reconnect-ws {:instance-id api-name}]))

(defn- reconnect-down-apis! []
  (doseq [api-name @ws-api-names]
    (when-not (true? (ready? @rf-db/app-db api-name))
      (reconnect! api-name))))

(defonce a-last-close (r/atom {}))
;; the websockets that `watch-new-sockets!` has already seen
(defonce ^:private known-sockets (js/WeakSet.))

(defn- send-connection-init!
  "Sends the first message of a websocket with the older protocol, which tells the server who is
   connected. An explicit nil as the payload sends none."
  [ws {:keys [connection-init-payload] :or {connection-init-payload {}}}]
  (when connection-init-payload
    (.send ws (js/JSON.stringify (clj->js {:type    "connection_init"
                                           :payload connection-init-payload})))))

(defn- close-replaced!
  "Closes a websocket of graphql-transport-ws that another one has replaced while it was waiting for
   its acknowledgement, as after a `reconnect!` at that moment. re-graph would take that one for the
   new websocket's, send on it too early, and the server would close it. Without its `onclose`,
   re-graph does not connect once more for it, and `watch-new-sockets!` does not report it."
  [{ws :connection ready? :ready?}]
  (when (and ws (not ready?) (= (.-readyState ws) js/WebSocket.OPEN))
    (set! (.-onclose ws) nil)
    (.close ws)))

(defn- watch-new-sockets!
  "Sends the connection_init on every new websocket of our own APIs that speaks the older protocol,
   and records the code and reason of its close. re-graph sets its own `onclose` and drops the event,
   so this adds a listener beside it.

   re-graph would send the init too, but in an event of its own, which re-frame handles after all
   that are waiting by then: the subscriptions that go out again after a reconnect, or a call made
   just as the websocket opened. The server would run those without the payload. Here nothing can
   be earlier, because re-graph puts a websocket into app-db only when it has opened, and every other
   message takes it from there in a later event.

   With graphql-transport-ws the init is re-graph's. Nothing but a ping can overtake it there,
   because re-graph holds everything back until the server has acknowledged it. A second one would
   make the server close the connection."
  [old-db db]
  (doseq [[api-name instance-state] (:re-graph db)]
    (let [ws (get-in instance-state [:ws :connection])]
      (when (and ws (not (.has known-sockets ws)))
        (.add known-sockets ws)
        ;; An instance that the app made itself is not in a-apis. re-graph sends the init of those.
        (when-let [ws-options (get-in @a-apis [api-name :options :ws])]
          (if (re-graph-internals/transport-ws? instance-state)
            (close-replaced! (get-in old-db [:re-graph api-name :ws]))
            (send-connection-init! ws ws-options)))
        (.addEventListener ws "close"
                           (fn [event]
                             (when (.-onclose ws)
                               (swap! a-last-close assoc api-name
                                      {:code   (.-code event)
                                       :reason (.-reason event)}))))))))

(defn last-close-reaction
  [api-name]
  (ratom/make-reaction (fn [] (get @a-last-close api-name))))

;; ===== opening an API =====

(declare connect!)

(defn open-api!
  "Makes the connection of a declared API, unless it is there already. Returns whether it did."
  [api-name]
  (let [{:keys [options opened?]} (get @a-apis api-name)
        open? (and (some? options) (not opened?))]
    (when open?
      (connect! api-name options))
    open?))

;; ===== calls =====

;; What `core/execute` returns. Everything that one call owns is in here, and nothing that
;; another one uses:
;;   a-opts   - its latest options
;;   a-stored - what it shows, see `bangmod.graphql-api.call`
;;   a-latest - the number of its latest request, for a query or a mutation
;;   a-status - of a subscription. :idle while it has no subscription, before the first one or when
;;              the library has ended it, :live, or :released for good
;;   view     - what it derefs to. A reaction, because Reagent batches what depends on one
;; A subscription's slot has the call itself as its id, see `slots` below. No other slot can equal it.
(deftype Call [api-name query-type query-name a-opts a-stored a-latest a-status view]
  IDeref
  (-deref [_] @view))

(defn call? [x]
  (instance? Call x))

(defonce ^:private a-cleared (r/atom 0))

(defn- make-call [api-name query-type query-name]
  (let [a-stored (r/atom nil)
        a-status (r/atom :idle)
        shown    #(call/visible @a-stored @a-cleared)]
    (->Call api-name query-type query-name (atom {}) a-stored (atom 0) a-status
            (if (= :subscription query-type)
              (let [ready (ws-ready-reaction api-name)]
                (ratom/make-reaction
                  (fn []
                    (assoc (or (shown) call/waiting)
                           :connected? (and (= :live @a-status) (true? @ready))))))
              (ratom/make-reaction shown)))))

(defn- show! [^Call call f]
  (swap! (.-a-stored call) call/store @a-cleared f))

(defn- report!
  "Calls a callback of the app. Anything it throws goes to the console from a task of its own. Here
   it would drop whatever else is waiting in re-frame's queue."
  [f x]
  (when f
    (try (f x)
         (catch :default e (js/setTimeout #(throw e) 0))))
  nil)

(defn- push! [^Call call response]
  (let [{:keys [data error] :as result} (call/result (.-query-name call) response)
        {:keys [on-message on-error]}   @(.-a-opts call)]
    (show! call #(call/after-push % result))
    (when (call/data? result)
      (report! on-message data))
    (when error
      (report! on-error error))))

;; ===== subscriptions =====

;; [api-name query-name] -> the variables it was last subscribed with. Components may call
;; `graphql-subscribe` on every render, so it does nothing while these stay the same.
(defonce a-subscribed-variables (atom {}))

;; [api-name query-name] -> whose data the slot in `a-data` holds, see `bangmod.graphql-api.slot`.
;; Separate from a-subscribed-variables, which a dropped socket erases: the response stays on
;; screen through a reconnect or a new token, because emptying it would unmount whatever is
;; rendered from it, together with what the user has typed there.
(defonce a-slot-owners (atom {}))

;; [api-name query-name] -> the re-graph id it was last opened under, a new one every time. With
;; the query name as the id, a late error or `complete` of a replaced subscription would be taken
;; for the next one's. re-graph then drops the live subscription, and its data never arrives.
;; Kept through a dropped socket, as re-graph keeps its entry.
(defonce ^:private a-subscription-ids (atom {}))
;; [api-name query-name] -> the :user-id it was subscribed for. Unlike the owner of the slot it
;; survives `clear-cache!`, so that a reconnect after a logout still knows whose it was.
(defonce ^:private a-subscription-users (atom {}))
(defonce ^:private a-subscription-count (atom 0))

;; ===== slots =====
;; A slot is [api-name query-name], which everybody who names the query shares, or
;; [api-name query-name id] for a caller that passes :query-id. The atoms above are keyed by it. The
;; id is the `Call` for a subscription of `execute`, which keeps its response itself.

;; [api-name query-type query-name id] -> the latest response of a slot with an id. Apart from
;; a-data, whose shape apps rely on.
(defonce a-id-data (r/atom {}))
(defonce ^:private a-id-reactions (atom {}))

;; slot -> how many callers have subscribed and not unsubscribed yet. Only slots with an id are
;; counted: the shared ones have callers that never unsubscribe.
(defonce ^:private a-slot-counts (atom {}))

(defn- slot-call
  "The call that owns a slot, or nil."
  [slot]
  (let [id (nth slot 2 nil)]
    (when (call? id) id)))

(defn slot-data
  "The atom that holds the response of a slot, and the path to it. Not for the slot of a call."
  [[api-name query-name :as slot] query-type]
  (if (= 2 (count slot))
    [a-data [api-name query-type query-name]]
    [a-id-data [api-name query-type query-name (nth slot 2)]]))

(defn- read-slot [slot query-type]
  ;; `subscribe-slot!` runs while a component renders. A reactive read of the whole atom there
  ;; would render that component again on every change of any slot.
  (binding [ratom/*ratom-context* nil]
    (if-let [^Call call (slot-call slot)]
      (let [{:keys [message-count] :as shown} (call/visible @(.-a-stored call) @a-cleared)]
        ;; An error beside the last good data is no reason to drop the data.
        (when (and shown (pos? message-count))
          {:data shown}))
      (let [[data path] (slot-data slot query-type)]
        (get-in @data path)))))

(defn- write-slot! [slot query-type response]
  (let [[data path] (slot-data slot query-type)]
    (swap! data assoc-in path response)))

(defn- empty-slot! [slot query-type]
  (if-let [call (slot-call slot)]
    (show! call (constantly nil))
    (write-slot! slot query-type nil)))

(defn- forget-reaction [reactions path reaction]
  (cond-> reactions
    (identical? reaction (get reactions path)) (dissoc path)))

(defn id-reaction
  "A reaction of the slot with `id`, nil for a query that is not declared. It is the same one
   for as long as something reads it."
  [api-name query-type query-name id]
  (when (get-in @api-queries [api-name query-type query-name])
    (let [path [api-name query-type query-name id]]
      (or (get @a-id-reactions path)
          (let [this     (volatile! nil)
                reaction (ratom/make-reaction
                           (fn [] (get-in @a-id-data path))
                           :on-dispose (fn [_] (swap! a-id-reactions forget-reaction path @this)))]
            (vreset! this reaction)
            (swap! a-id-reactions assoc path reaction)
            reaction)))))

(defn- queued?
  "Whether re-graph holds the event with `id` back until its websocket is ready."
  [db id]
  (some (fn [[_ event]] (= id (:id event))) (get-in db [:ws :queue])))

(defn- without-queued [db id]
  (cond-> db
    (queued? db id) (update-in [:ws :queue]
                               #(into [] (remove (fn [[_ event]] (= id (:id event)))) %))))

(rf/reg-event-fx
  ::stop-subscription
  (re-graph-internals/interceptors)
  (fn [{:keys [db]} {:keys [instance-id id again?]}]
    (cond
      (get-in db [:subscriptions id])
      {:dispatch [::re-graph/unsubscribe {:instance-id instance-id :id id}]}

      (queued? db id)
      {:db (without-queued db id)}

      ;; At the moment when the websocket is ready it is neither. re-graph has moved what it held back
      ;; to the end of re-frame's queue, and a stop sent now would overtake its start. The server
      ;; would then go on with it until the connection closes. So look once more, behind the start.
      (not again?)
      {:dispatch [::stop-subscription {:instance-id instance-id :id id :again? true}]})))

(defn- close-subscription! [[api-name :as slot]]
  (when-let [id (get @a-subscription-ids slot)]
    (swap! a-subscription-ids dissoc slot)
    (rf/dispatch [::stop-subscription {:instance-id api-name :id id}])))

(defn- next-id
  "An id for re-graph that nothing has had before."
  [query-name]
  (str (name query-name) "#" (swap! a-subscription-count inc)))

(defn- open-subscription! [[api-name query-name :as slot] variables]
  (open-api! api-name)
  (let [owner (get @a-slot-owners slot)
        id    (next-id query-name)]
    (close-subscription! slot)
    (swap! a-subscription-ids assoc slot id)
    (re-graph/subscribe
      {:instance-id api-name
       :id          id
       :query       (get-in @api-queries [api-name :subscription query-name])
       :variables   variables
       :callback    (fn [data]
                      ;; A push that was already on its way when the slot was opened again, or
                      ;; went to another owner, is not its data.
                      (when (and (= id (get @a-subscription-ids slot))
                                 (= owner (get @a-slot-owners slot)))
                        (if-let [call (slot-call slot)]
                          (push! call data)
                          (write-slot! slot :subscription data))))})))

(defn- subscribe-slot!
  "Makes `variables` the subscription of a slot. Does nothing while they are the same."
  [slot variables]
  (when (not= variables (get @a-subscribed-variables slot))
    (let [auth  (current-auth)
          owner (slot/owner auth variables)]
      (swap! a-subscribed-variables assoc slot variables)
      (swap! a-subscription-users assoc slot (:user-id auth))
      (when-not (slot/keep-response? (get @a-slot-owners slot) owner (read-slot slot :subscription))
        (empty-slot! slot :subscription))
      (swap! a-slot-owners assoc slot owner)
      (open-subscription! slot variables))))

(defn graphql-subscribe
  [api-name query-name variables]
  (subscribe-slot! [api-name query-name] variables))

;; api-name -> {slot variables}: what it was subscribed to when its socket dropped, sent again
;; once the socket is back. Leaving that to the next render would lose the data of a component
;; that does not happen to render again.
(defonce ^:private a-resume-variables (atom {}))

(defn- forget-slot!
  "Neither a reconnect nor a token change sends a forgotten slot again, and the next
   `graphql-subscribe` for it starts empty, even with the same variables."
  [[api-name :as slot]]
  (swap! a-subscribed-variables dissoc slot)
  (swap! a-slot-owners dissoc slot)
  (swap! a-subscription-users dissoc slot)
  (swap! a-resume-variables update api-name dissoc slot))

(defn graphql-unsubscribe
  [api-name query-name]
  (let [slot [api-name query-name]]
    (close-subscription! slot)
    (forget-slot! slot)))

(defn resubscribe-slot!
  [slot]
  (when-let [variables (get @a-subscribed-variables slot)]
    (open-subscription! slot variables)))

(defn resubscribe!
  [api-name query-name]
  (resubscribe-slot! [api-name query-name]))

(defn clear-slot!
  "Ends the subscription of a slot and forgets it. A shared slot is emptied. One with an id is
   removed, with its count, so that ids made from data do not pile up. A call goes on showing what
   it has."
  [slot]
  (close-subscription! slot)
  (forget-slot! slot)
  (if (slot-call slot)
    (swap! a-slot-counts dissoc slot)
    (let [[data path] (slot-data slot :subscription)]
      (if (= 2 (count slot))
        (swap! data assoc-in path nil)
        (do (swap! a-slot-counts dissoc slot)
            (swap! data slot/dissoc-in path))))))

(defn clear-subscription!
  [api-name query-name]
  (clear-slot! [api-name query-name]))

(defn retain-subscription!
  "One more caller of a slot with an id. The first one sends the subscription, and so does one
   that brings other variables."
  [slot variables]
  (swap! a-slot-counts slot/retain slot)
  (subscribe-slot! slot variables))

(defn release-subscription!
  "One caller of a slot with an id less. The last one ends the subscription and removes the
   slot. Does nothing for a slot that nobody holds."
  [slot]
  (let [[before after] (swap-vals! a-slot-counts slot/release slot)]
    (when (and (contains? before slot) (not (contains? after slot)))
      (clear-slot! slot))
    nil))

(defn clear-cache!
  "a-subscribed-variables stays, with its users: emptying a-data renders the page again, which
   would otherwise subscribe at once and fill the cache that a logout has just emptied. What a
   dropped socket is to resume goes, except for calls: those end with their component, and one
   that is still there goes on waiting for its data."
  []
  (reset! a-slot-owners {})
  (swap! a-resume-variables update-vals #(into {} (filter (comp slot-call key)) %))
  (swap! a-cleared inc)
  (reset! a-id-data {})
  (reset! a-data {}))

;; ===== reconnect =====

(defonce ^:private last-ws-ready (atom {}))

(defn- slots-of [slots api-name]
  (into {} (filter (fn [[slot _]] (= (first slot) api-name))) slots))

(defn- suspend-subscriptions!
  "The next connection starts without any subscription on the server. Forgetting the variables
   makes the next `graphql-subscribe` send them, although they have not changed."
  [api-name]
  (let [slots (slots-of @a-subscribed-variables api-name)]
    (swap! a-resume-variables assoc api-name slots)
    (swap! a-subscribed-variables #(reduce dissoc % (keys slots)))))

(defn- end-for-user!
  "Ends the subscription of a slot whose user has gone. A shared slot is filled again by whoever
   subscribes next. A call has nobody but its component, which would wait for an answer that never
   comes, so it says what has happened."
  [slot]
  (clear-slot! slot)
  (when-let [^Call call (slot-call slot)]
    (reset! (.-a-status call) :idle)
    (show! call (constantly (assoc call/waiting :error call/user-changed)))
    (report! (:on-error @(.-a-opts call)) call/user-changed)))

(defn- resume-subscriptions! [api-name]
  (doseq [[slot variables] (get @a-resume-variables api-name)
          ;; an :on-error of the app, called for a slot before this one, may have ended it
          :when (contains? (get @a-resume-variables api-name) slot)]
    (swap! a-resume-variables update api-name dissoc slot)
    ;; a component that rendered first has already subscribed again
    (when-not (contains? @a-subscribed-variables slot)
      (let [auth (current-auth)]
        (if (slot/send-again? (get @a-subscription-users slot) auth variables)
          (subscribe-slot! slot (slot/with-current-token auth variables))
          (end-for-user! slot))))))

(defn- watch-ready! [db]
  (doseq [api-name @ws-api-names]
    (let [now    (ready? db api-name)
          before (get @last-ws-ready api-name)]
      (when (not= now before)
        (swap! last-ws-ready assoc api-name now))
      (when (and (true? before) (false? now))
        (suspend-subscriptions! api-name))
      (when (and (false? before) (true? now))
        (resume-subscriptions! api-name)))))

;; ===== token change =====

(defn- resubscribe-with-current-token!
  "Sends every live subscription of the current user again that still holds another token. One
   already sent, by a render or `resume-subscriptions!`, holds the current token and is skipped,
   and a render coming later finds the variables unchanged. So each is sent once, whoever comes
   first."
  []
  (let [{:keys [token user-id]} (current-auth)]
    (when (and token user-id)
      (doseq [[slot variables] @a-subscribed-variables]
        (when (and (contains? variables :accessToken)
                   (not= token (:accessToken variables))
                   (= user-id (get-in @a-slot-owners [slot :user-id])))
          (subscribe-slot! slot (assoc variables :accessToken token)))))))

(defn auth-changed!
  "Deferred, because an app may store the token and the user one after the other and call this
   in between, when the two do not match."
  []
  (js/setTimeout resubscribe-with-current-token! 0)
  nil)

;; ===== watches and listeners =====
;; Installed by the first call that needs them and not when this namespace loads, so that
;; requiring it changes nothing and works where there is no browser. The flags are defonce: a hot
;; reload must not add a second listener.

(defn- browser-online? []
  ;; Only a real `false` says offline. Node has a `navigator` without `onLine`.
  (not (and (exists? js/navigator) (false? (.-onLine js/navigator)))))

(defonce a-online (r/atom (browser-online?)))

(defonce ^:private watching-network? (atom false))
(defonce ^:private watching-sockets? (atom false))

(defn watch-network!
  "Keeps `a-online` up to date. A websocket on a dead network can stay ready for a minute or more,
   so this is the first to know."
  []
  (when (and (exists? js/window) (compare-and-set! watching-network? false true))
    (reset! a-online (browser-online?))
    (.addEventListener js/window "offline" (fn [_] (reset! a-online false)))
    (.addEventListener js/window "online" (fn [_]
                                            (reset! a-online true)
                                            (reconnect-down-apis!))))
  nil)

(defn watch-sockets!
  "Follows the websockets of all APIs, and reconnects those that are down when the network is back
   or the tab becomes visible. A reconnect timer may not have run while the tab was hidden or the
   computer asleep."
  []
  (watch-network!)
  (when (compare-and-set! watching-sockets? false true)
    (add-watch rf-db/app-db ::watch-sockets (fn [_ _ old-db db]
                                              (watch-new-sockets! old-db db)
                                              (watch-ready! db)))
    (when (exists? js/document)
      (.addEventListener js/document "visibilitychange"
                         (fn [_]
                           (when (= "visible" (.-visibilityState js/document))
                             (reconnect-down-apis!))))))
  nil)

;; ===== api =====

(defn- re-graph-options
  "`options` for re-graph. Its own resuming is never wanted: it replays each subscription as first
   sent, with the token of that time. Its connection_init is wanted only with graphql-transport-ws,
   see `watch-new-sockets!`."
  [api-name {:keys [ws] :as options}]
  (-> options
      (dissoc :ping-interval-seconds)
      (assoc :instance-id api-name
             ;; nil has to be there: without the key re-graph connects to /graphql-ws, and
             ;; queries wait for that connection instead of using HTTP.
             :ws (when ws
                   (cond-> (assoc ws :resume-subscriptions? false)
                     (not (re-graph-internals/transport-ws? options))
                     (assoc :connection-init-payload nil))))))

(defn- declare-queries!
  "Throws for a spec that has a mistake, before anything is registered."
  [api-name spec]
  (let [per-type (fn [f] (into {} (map (fn [query-type] [query-type (f query-type (get spec query-type))]))
                               query/query-types))
        queries  (per-type make-query)]
    (swap! api-queries update api-name merge queries)
    (swap! a-call-options update api-name merge (per-type (fn [_ specs] (query/call-options specs))))
    (make-reaction api-name)))

(defn- connect! [api-name {:keys [ws ping-interval-seconds] :as options}]
  (swap! a-apis assoc api-name {:options options :opened? true})
  (when ws
    (swap! ws-api-names conj api-name)
    (watch-sockets!))
  (re-graph/init (re-graph-options api-name options))
  ;; only a websocket needs keeping alive
  (when ws
    (swap! a-ping-intervals assoc api-name
           (if (some? ping-interval-seconds) ping-interval-seconds default-ping-interval-seconds))
    (start-ping! api-name)))

(defn make-api
  [api-name options spec]
  (declare-queries! api-name spec)
  (connect! api-name options))

(defn defapi
  "Only declares the API. Its connection waits for the first use, so that this can stand at the top
   level of a namespace: the app has set up its session and its app-db by then, and a hot reload,
   which runs this again, finds the connection there and only replaces the queries."
  [api-name options spec]
  (declare-queries! api-name spec)
  (swap! a-apis update api-name #(if (:opened? %) % {:options options}))
  nil)

(defn- send!
  "Sends a query or a mutation, whose response `on-response` gets. Without an `id` re-graph makes
   one."
  [query-type api-name query-name variables id on-response]
  (open-api! api-name)
  ((case query-type :query re-graph/query :mutation re-graph/mutate)
   (cond-> {:instance-id api-name
            :query       (get-in @api-queries [api-name query-type query-name])
            :variables   variables
            :callback    on-response}
     id (assoc :id id))))

(defn- send-slot!
  "Sends a query or a mutation. Its response goes to the slot and to the channel returned."
  [query-type [api-name query-name :as slot] variables]
  (let [c (a/chan 1)]
    (send! query-type api-name query-name variables nil
           (fn [data]
             (write-slot! slot query-type data)
             (a/go (a/>! c data))))
    c))

(defn query-slot!
  [slot variables]
  (send-slot! :query slot variables))

(defn mutate-slot!
  [slot variables]
  (send-slot! :mutation slot variables))

(defn graphql-query
  [api-name query-name variables]
  (query-slot! [api-name query-name] variables))

(defn graphql-mutate
  [api-name query-name variables]
  (mutate-slot! [api-name query-name] variables))

;; ===== execute =====

(defn- untracked
  "Calls `f` outside the render that may be running. The component would otherwise render again for
   whatever `f` derefs, such as the session that the auth provider reads."
  [f]
  (binding [ratom/*ratom-context* nil]
    (f)))

(rf/reg-event-db
  ::forget-queued
  ;; A request waits in re-graph's queue until its websocket is ready. One whose caller was told that
  ;; it had failed must not be sent after that, least of all a mutation.
  (re-graph-internals/interceptors)
  (fn [db {:keys [id]}]
    (without-queued db id)))

(defn- variables-of
  "The variables of a call: its :params, and the provider's token where the query takes one and
   the call has not brought its own."
  [api-name query-type query-name {:keys [params]}]
  (let [token (when (get-in @a-call-options [api-name query-type query-name :token?])
                (:token (current-auth)))]
    (cond-> (or params {})
      (and token (not (contains? params :accessToken))) (assoc :accessToken token))))

(defn- ask!
  "Sends a query or a mutation. Returns a channel that always delivers one `call/result`."
  [api-name query-type query-name variables]
  (let [id (next-id query-name)]
    (call/ask! {:query-name query-name
                :timeout-ms (get-in @a-call-options [api-name query-type query-name :timeout-ms])
                :fire!      #(send! query-type api-name query-name variables id %)
                :give-up!   #(rf/dispatch [::forget-queued {:instance-id api-name :id id}])})))

(defn raw-execute
  [api-name query-type query-name opts]
  (untracked
    #(ask! api-name query-type query-name (variables-of api-name query-type query-name opts))))

(defn- call-slot [^Call call]
  [(.-api-name call) (.-query-name call) call])

(defn- run-subscription! [^Call call variables]
  (let [slot (call-slot call)]
    (case @(.-a-status call)
      ;; Its component has gone, and nobody would end another subscription.
      :released nil
      :idle     (do (reset! (.-a-status call) :live)
                    (retain-subscription! slot variables))
      :live     (if (= variables (get @a-subscribed-variables slot))
                  (resubscribe-slot! slot)
                  (subscribe-slot! slot variables)))))

(defn- run-request! [^Call call variables]
  (let [api-name   (.-api-name call)
        query-type (.-query-type call)
        query-name (.-query-name call)]
    (call/request! {:a-stored (.-a-stored call) :a-latest (.-a-latest call) :a-cleared a-cleared}
                   (slot/owner (current-auth) variables)
                   (ask! api-name query-type query-name variables))))

(defn execute-again!
  "Runs a call once more. What `opts` leaves out stays as it was."
  [^Call call opts]
  (untracked
    (fn []
      (let [query-type (.-query-type call)
            opts       (swap! (.-a-opts call) merge opts)
            variables  (variables-of (.-api-name call) query-type (.-query-name call) opts)]
        (if (= :subscription query-type)
          (run-subscription! call variables)
          (run-request! call variables)))))
  call)

(defn execute
  [api-name query-type query-name opts]
  (when (= :subscription query-type)
    (open-api! api-name)
    (when-not (contains? @ws-api-names api-name)
      (throw (ex-info (str (name query-name) " in API: " (name api-name) " is a subscription, and the"
                           " API has no websocket. Add :ws to its options.")
                      {:api-name api-name :query-name query-name}))))
  (execute-again! (make-call api-name query-type query-name) opts))

(defn unsubscribe!
  "Ends the subscription of a call, for good. Its slot is its own, so this can end no other one,
   whatever has happened to the slots in between."
  [x]
  (when (call? x)
    (let [^Call call x]
      (when (and (= :subscription (.-query-type call))
                 (not= :released (untracked #(deref (.-a-status call)))))
        (reset! (.-a-status call) :released)
        (release-subscription! (call-slot call)))))
  nil)
