(ns bangmod.datatable.server
  "The pagination of a table, and data that is loaded one page at a time by a call that reads
   it.

   The arguments of the call are a reaction, and making the call is a step of its own. So only
   what the arguments deref is followed. The call itself may read app state, as an auth token
   provider does, without being repeated whenever that state changes. And a deref never sends a
   request, although a reaction nobody watches runs again on every one."
  (:require [bangmod.datatable.calls :as calls]
            [bangmod.datatable.check :refer [check]]
            [reagent.core :as r]
            [reagent.ratom :as ratom]))

(defn untracked
  "Calls `f` outside the render or reaction that may be running, which would otherwise follow
   whatever `f` derefs."
  [f]
  (binding [ratom/*ratom-context* nil]
    (f)))

;; `a-sources` holds the sources in use whose call may read this pagination.
(deftype Pagination [a-state a-sources]
  IDeref
  (-deref [_] @a-state))

(defn pagination [state]
  (->Pagination (r/atom state) (atom #{})))

(defn- look! [{:keys [a-log a-args a-pagination]}]
  (swap! a-log calls/look @a-args (some-> @a-pagination deref)))

(defn move!
  "Changes the state of a pagination to `(f state)`."
  [^Pagination pagination f]
  (untracked
    (fn []
      (let [a-state (.-a-state pagination)
            sources @(.-a-sources pagination)
            before  @a-state
            after   (f before)]
        (when (not= before after)
          (run! look! sources)
          (let [seen (mapv #(:seen @(:a-log %)) sources)]
            (reset! a-state after)
            ;; Its rows would stay as they are under another page number.
            (when (some true? (map #(= %1 @(:a-args %2)) seen sources))
              (reset! a-state before)
              (throw (ex-info (str "datatable: the arguments of the call in serverside-data are"
                                   " the same for " (pr-str before) " and " (pr-str after)
                                   ". Deref the pagination in them, e.g. {:params @pagination}")
                              {:before before :after after})))
            (run! look! sources)))))))

;; `a-shown` is a reaction of the latest answer:
;;   :response   - what it was, nil when there is none yet
;;   :pagination - the pagination it was asked for with
;;   :loading?   - whether a newer call is out
(deftype ServerData [a-shown a-pagination]
  IDeref
  (-deref [_]
    (let [{:keys [response loading?]} @a-shown]
      (if (and loading? (map? response))
        (assoc response :loading? true)
        response))))

(defn- shown
  "What there is to show while `request` is the latest call: its answer, or until that arrives
   the answer that was shown before it."
  [{:keys [source pagination before]}]
  (let [response (some-> source deref)]
    (if (some? response)
      {:response response :pagination pagination :loading? false}
      (assoc before :loading? true))))

(defn- source-of
  "What the call returned. If it threw, something that throws the same when the component derefs
   it, which is where an error in a call made while rendering would have ended up."
  [call args]
  (try
    (let [source (call args)]
      (check (satisfies? IDeref source)
             (str "the call in serverside-data to return something to deref, as"
                  " bangmod.http-api.core/execute does")
             source))
    (catch :default e
      (reify IDeref (-deref [_] (throw e))))))

(defn- send-due!
  "Makes the call if its arguments have changed and something still shows the answer."
  [{:keys [call a-args a-log a-pagination a-request a-active?] :as parts}]
  (when @a-active?
    (let [^Pagination pagination @a-pagination]
      (when pagination
        (swap! (.-a-sources pagination) conj parts))
      (look! parts)
      ;; The page the user was on means nothing in another list, and may not exist there.
      (when (and pagination (:filtered? @a-log))
        (move! pagination #(assoc % :page 0)))
      (when (calls/due? @a-log)
        (let [args   @a-args
              state  (some-> pagination deref)
              before (shown @a-request)]
          (reset! a-log (calls/sent args state))
          (reset! a-request {:source (source-of call args) :pagination state :before before}))))))

(defn- schedule!
  "Has `send-due!` run once everything that is going on is done. Fields of a filter form get
   their first value while the component renders, and changing the filter and the page in one
   handler is one change. Two microtasks, because Reagent stops the reactions of an unmounted
   component in one: a filter change that also removes the table must not load it again."
  [{:keys [a-scheduled?] :as parts}]
  (when-not @a-scheduled?
    (reset! a-scheduled? true)
    (js/queueMicrotask
      (fn []
        (js/queueMicrotask
          (fn []
            (reset! a-scheduled? false)
            (send-due! parts)))))))

(defn server-data
  "Data from `(call (read-args))`, made when something first shows it and again whenever
   `read-args` returns something else, for as long as something does."
  [read-args call]
  (let [a-args       (r/reaction (read-args))
        a-request    (r/atom nil)
        a-pagination (atom nil)
        a-active?    (atom false)
        parts        {:call call :a-args a-args :a-request a-request :a-pagination a-pagination
                      :a-active? a-active? :a-log (atom nil) :a-scheduled? (atom false)}
        a-shown      (ratom/make-reaction
                       (fn []
                         ;; Only to run again when they change.
                         @a-args
                         ;; False for a deref in an event handler, with nothing to show it.
                         (when (ratom/reactive?)
                           (reset! a-active? true)
                           (schedule! parts))
                         (shown @a-request))
                       :on-dispose
                       (fn [_]
                         (reset! a-active? false)
                         (when-let [^Pagination pagination @a-pagination]
                           (swap! (.-a-sources pagination) disj parts))))]
    (->ServerData a-shown a-pagination)))

(defn follow!
  "Tells `data` which pagination its call reads."
  [^ServerData data pagination]
  (reset! (.-a-pagination data) pagination))
