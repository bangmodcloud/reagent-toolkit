(ns bangmod.graphql-api.internal
  (:require [bangmod.graphql-api.query :as query]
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
;; [api-name query-type query-name] -> the latest response. Public on purpose: an app may write
;; to it, for example to forget the result of a mutation.
(defonce a-data (r/atom {}))
(defonce a-reactions (r/atom {}))

;; Every API with a websocket, added by `make-api`. The watches below act on all of them.
(defonce ws-api-names (atom #{}))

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
        {::re-graph-internals/send-ws [ws ping-message]}))))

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
;; api-name -> the websocket that already has the listener below
(defonce ^:private ws-close-listeners (atom {}))

(defn- watch-close!
  "Records the close code and reason of every new websocket. re-graph sets its own `onclose` and
   drops the event, so this adds a listener beside it, on the socket re-graph keeps in app-db."
  [db]
  (doseq [[api-name instance-state] (:re-graph db)]
    (let [ws (get-in instance-state [:ws :connection])]
      (when (and ws (not (identical? ws (get @ws-close-listeners api-name))))
        (swap! ws-close-listeners assoc api-name ws)
        (.addEventListener ws "close"
                           (fn [event]
                             (swap! a-last-close assoc api-name
                                    {:code   (.-code event)
                                     :reason (.-reason event)})))))))

(defn last-close-reaction
  [api-name]
  (ratom/make-reaction (fn [] (get @a-last-close api-name))))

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
;; [api-name query-name id] for a caller that passes :query-id. The atoms above are keyed by it.

;; [api-name query-type query-name id] -> the latest response of a slot with an id. Apart from
;; a-data, whose shape apps rely on.
(defonce a-id-data (r/atom {}))
(defonce ^:private a-id-reactions (atom {}))

;; slot -> how many callers have subscribed and not unsubscribed yet. Only slots with an id are
;; counted: the shared ones have callers that never unsubscribe.
(defonce ^:private a-slot-counts (atom {}))

(defn slot-data
  "The atom that holds the response of a slot, and the path to it."
  [[api-name query-name :as slot] query-type]
  (if (= 2 (count slot))
    [a-data [api-name query-type query-name]]
    [a-id-data [api-name query-type query-name (nth slot 2)]]))

(defn- read-slot [slot query-type]
  (let [[data path] (slot-data slot query-type)]
    ;; `subscribe-slot!` runs while a component renders. A reactive read of the whole atom there
    ;; would render that component again on every change of any slot.
    (binding [ratom/*ratom-context* nil]
      (get-in @data path))))

(defn- write-slot! [slot query-type response]
  (let [[data path] (slot-data slot query-type)]
    (swap! data assoc-in path response)))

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

(defn- close-subscription! [[api-name :as slot]]
  (when-let [id (get @a-subscription-ids slot)]
    (swap! a-subscription-ids dissoc slot)
    (re-graph/unsubscribe {:instance-id api-name :id id})))

(defn- open-subscription! [[api-name query-name :as slot] variables]
  (let [owner (get @a-slot-owners slot)
        id    (str (name query-name) "#" (swap! a-subscription-count inc))]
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
                        (write-slot! slot :subscription data)))})))

(defn- subscribe-slot!
  "Makes `variables` the subscription of a slot. Does nothing while they are the same."
  [slot variables]
  (when (not= variables (get @a-subscribed-variables slot))
    (let [auth  (current-auth)
          owner (slot/owner auth variables)]
      (swap! a-subscribed-variables assoc slot variables)
      (swap! a-subscription-users assoc slot (:user-id auth))
      (when-not (slot/keep-response? (get @a-slot-owners slot) owner (read-slot slot :subscription))
        (write-slot! slot :subscription nil))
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
   removed, with its count, so that ids made from data do not pile up."
  [slot]
  (close-subscription! slot)
  (forget-slot! slot)
  (let [[data path] (slot-data slot :subscription)]
    (if (= 2 (count slot))
      (swap! data assoc-in path nil)
      (do (swap! a-slot-counts dissoc slot)
          (swap! data slot/dissoc-in path)))))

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
   would otherwise subscribe at once and fill the cache that a logout has just emptied."
  []
  (reset! a-slot-owners {})
  (reset! a-resume-variables {})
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

(defn- resume-subscriptions! [api-name]
  (when-let [slots (not-empty (get @a-resume-variables api-name))]
    (swap! a-resume-variables dissoc api-name)
    (doseq [[slot variables] slots]
      ;; a component that rendered first has already subscribed again
      (when-not (contains? @a-subscribed-variables slot)
        (let [auth (current-auth)]
          (if (slot/send-again? (get @a-subscription-users slot) auth variables)
            (subscribe-slot! slot (slot/with-current-token auth variables))
            (clear-slot! slot)))))))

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
    (add-watch rf-db/app-db ::watch-sockets (fn [_ _ _ db]
                                              (watch-close! db)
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
   sent, with the token of that time."
  [api-name {:keys [ws] :as options}]
  (-> options
      (dissoc :ping-interval-seconds)
      (assoc :instance-id api-name
             ;; nil has to be there: without the key re-graph connects to /graphql-ws, and
             ;; queries wait for that connection instead of using HTTP.
             :ws (when ws (assoc ws :resume-subscriptions? false)))))

(defn make-api
  [api-name {:keys [ws ping-interval-seconds] :as options} {:keys [query mutation subscription]}]
  ;; First, as it throws for a spec that has a mistake.
  (let [queries {:query        (make-query :query query)
                 :mutation     (make-query :mutation mutation)
                 :subscription (make-query :subscription subscription)}]
    (swap! api-queries update api-name merge queries)
    (make-reaction api-name)
    (when ws
      (swap! ws-api-names conj api-name)
      (watch-sockets!))
    (re-graph/init (re-graph-options api-name options))
    ;; only a websocket needs keeping alive
    (when ws
      (swap! a-ping-intervals assoc api-name
             (if (some? ping-interval-seconds) ping-interval-seconds default-ping-interval-seconds))
      (start-ping! api-name))))

(defn- send!
  "Sends a query or a mutation. Its response goes to the slot and to the channel returned."
  [send query-type [api-name query-name :as slot] variables]
  (let [c (a/chan 1)]
    (send {:instance-id api-name
           :query       (get-in @api-queries [api-name query-type query-name])
           :variables   variables
           :callback    (fn [data]
                          (write-slot! slot query-type data)
                          (a/go (a/>! c data)))})
    c))

(defn query-slot!
  [slot variables]
  (send! re-graph/query :query slot variables))

(defn mutate-slot!
  [slot variables]
  (send! re-graph/mutate :mutation slot variables))

(defn graphql-query
  [api-name query-name variables]
  (query-slot! [api-name query-name] variables))

(defn graphql-mutate
  [api-name query-name variables]
  (mutate-slot! [api-name query-name] variables))
