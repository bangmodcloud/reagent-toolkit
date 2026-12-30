# Integration reference

Combining the modules, version 0.10.1. Examples use the aliases and definitions from
[SKILL.md](../SKILL.md#canonical-code) and `new-project` from
[form.md](form.md#use-the-response).

- [Namespaces](#namespaces)
- [Session](#session)
- [Start the app](#start-the-app)
- [Test under Node](#test-under-node)
- [Older versions](#older-versions)

## Namespaces

- `defapi` registers when its namespace loads. Require the endpoint namespaces from the startup
  namespace, or calls throw "Endpoint not found".
- Pages refer to routes by keyword through `url-for`, so they never need to require the
  namespace that holds the tables. That avoids a cycle, because the tables require the pages.
- If clj-kondo reports unresolved symbols in `create-form-submission`, add
  `{:linters {:unresolved-symbol {:exclude [(bangmod.form.core/create-form-submission)]}}}`
  to `.clj-kondo/config.edn`.

## Session

Signs in and out, refreshes the token, returns people to where they were, and checks for an
existing session at boot. It assumes that the server keeps the session in a refresh cookie,
answers login and refresh with `{"token": "…"}`, and ends the session on logout with a 204.
Adapt all three.

```clojure
(http/defapi :session {:base-url "/api"}
  {:login   {:method :post :uri "/login"   :request-format :json :with-credentials true}
   :refresh {:method :post :uri "/refresh" :request-format :json :with-credentials true}
   :logout  {:method :post :uri "/logout"  :request-format :json :with-credentials true}})

(defonce token (atom nil))
(defonce return-to (atom nil))

;; :status is :checking, :in, :out, or :unknown when the check got no usable answer.
;; :id is new for every sign-in. `app` uses it to remount everything.
(defonce session (r/atom {:status :checking}))

(defn here []
  (str js/window.location.pathname js/window.location.search))

(defn at-login? []
  (= :login (:handler (router/match-path (here)))))

(defn accept-token! [{:keys [success? data]}]
  (when-let [new-token (and success? (:token data))]
    (reset! token new-token)))

(defn start-session! [result]
  (when (accept-token! result)
    (reset! session {:status :in :id (str (random-uuid))})))

(defn end-session! []
  (reset! token nil)
  (reset! session {:status :out}))

(defn refresh-token! []
  (a/go
    (accept-token! (a/<! (http/raw-execute :session :refresh)))
    true))

(defn session-over! [_result]
  (end-session!)
  (when-not (at-login?)
    (reset! return-to (here))
    (router/navigate! :login)))

(defn enter-app! []
  (let [path @return-to]
    (reset! return-to nil)
    (router/navigate! (or path :home))))

(defn check-session! []
  (reset! session {:status :checking})
  (a/go
    (if (start-session! (a/<! (http/raw-execute :session :refresh)))
      (when (at-login?) (enter-app!))
      ;; A 401 has already run session-over!. Any other failure says nothing about the session.
      (when (= :checking (:status @session))
        (reset! session {:status :unknown})))))

(defn login-page []
  (r/with-let [f      (form/create-form :login)
               login! (form/create-form-submission f [_ {:keys [email password]} dispatch]
                        (dispatch
                          (.then (request :session :login
                                          {:params {:email email :password password}})
                                 (fn [result]
                                   (when (start-session! result) (enter-app!))
                                   (outcome result)))))]
    [:form {:on-submit login! :no-validate true}
     [text-field f :email {:id "email" :label "Email" :type "email" :validators [required]}]
     [text-field f :password {:id "password" :label "Password" :type "password"
                              :validators [required]}]
     [submit-area f "Sign in"]]))

(defn logout-button []
  (r/with-let [f       (form/create-form :logout)
               logout! (form/create-form-submission f [_ _ dispatch]
                         (dispatch
                           (.then (request :session :logout {})
                                  (fn [{:keys [success?] :as result}]
                                    (when success?
                                      (end-session!)
                                      (router/navigate! :login))
                                    (outcome result)))))]
    [:form {:on-submit logout!}
     [submit-area f "Sign out"]]))
```

- `refresh-token!` is the stale handler. It completes even when the refresh fails, and then
  leaves the token alone, so a network error does not sign the person out. A refused refresh is
  a 401 and reaches `session-over!` by itself.
- A rejected login is a 401 too. `at-login?` keeps it from overwriting `return-to`.
- `token` is a plain atom because `execute` reads it during render. A Reagent atom would
  re-render every view on each refresh. Render from `session` instead.

### Signing out

`end-session!` only makes this tab forget its token. It does **not** end the server session: the
refresh cookie still works, so a reload signs the person in again, and tokens already issued
stay valid until the server revokes them or they expire. So `logout-button` waits for the server
and keeps the person signed in, with an error, if the request fails. What a successful logout
revokes is the server's contract. Check it.

### Changing the user

- Only a reaction **created after** the change is free of the previous user's data. One that
  stays mounted keeps its last `:data` until a new answer arrives, and also when that request
  fails. An open stream keeps the identity it connected with.
- So remount every owner when the session changes. `app` below does it with one key. Keep the
  header, menus and other views of user data inside that element. Close streams owned outside
  components yourself.
- Remounting does not clear shared endpoint state. `get-data-reaction` and the app-db mirror
  still hold the previous user's HTTP answers. If the app reads those, replace the `navigate!`
  after a successful logout with `(js/window.location.assign "/login")`.

The hook contracts are in [http-api.md](http-api.md#auth-hooks-and-401).

## Start the app

The order matters: endpoints at load, then auth hooks, then every route table, then `start!`,
which matches the current URL. The session check can navigate, so it comes after `start!`.

```clojure
(def routes
  ["" {"/"         [:home home]
       "/login"    [:login login-page]
       "/projects" [["/new"    [:projects/new new-project]]
                    [["/" :id] [:projects/detail project-page]]]}])

(def public-route? #{:login})

(defn app []
  (let [{:keys [status id]} @session]
    (cond
      (= :checking status)
      [:p "Checking your session…"]

      (or (= :in status) (public-route? @router/atom-matched-route))
      ^{:key (or id "signed-out")}
      [:main
       (when (= :in status) [logout-button])
       [views/matched-route-panel]]

      (= :unknown status)
      [:div
       [:p {:role "alert"} "Could not check your session."]
       [:button {:type "button" :on-click #(check-session!)} "Try again"]]

      :else
      [:a {:href (router/url-for :login) :on-click #(reset! return-to (here))} "Sign in"])))

(defonce root (delay (dom/create-root (js/document.getElementById "app"))))

(defn ^:dev/after-load render! []
  (dom/render @root [app]))

(defn init! []
  (http/set-auth-token-provider! (fn [] @token))
  (http/set-token-stale-handler! refresh-token!)
  (http/set-unauthorized-handler! session-over!)
  (router/register-routes routes)
  (router/start! {:default-component not-found})
  (check-session!)
  (render!))
```

Call `init!` once, as the build's `:init-fn`. With one table per feature, call
`register-routes` for each before `start!`.

| Session check | Protected URL | `/login` |
| --- | --- | --- |
| Running | "Checking…" | "Checking…" |
| Token received | The page | Goes to `return-to` or `:home` |
| 401 | Goes to `/login` and comes back after signing in | The login form |
| Network error, 5xx, or no token in the answer | "Try again". **No page mounts and no request goes out without a token** | The login form |
| Signed out, then the Back button | A "Sign in" link | The login form |

Add other pages that need no session to `public-route?`.

## Test under Node

A `:node-test` build needs npm `react` for every module. `bangmod.http-api.core`, and so
every view that requires it, also fails to load with "Cannot find module 'xmlhttprequest'"
until you run `npm install --save-dev xmlhttprequest`.

Form logic needs no DOM. Register fields as the view does and call the handler with nil for the
event. Pass the send function in as an argument so that a test can replace it.

```clojure
(defn rename-handler [f send!]
  (form/create-form-submission f [_ {:keys [name]} dispatch]
    (dispatch (send! (str/trim name)))))

(deftest rename-submission
  (async done
    (let [f      (form/create-form :rename-test {:initial-values {:name " Atlas "}})
          sent   (atom [])
          submit (rename-handler f (fn [name]
                                     (swap! sent conj name)
                                     (js/Promise.resolve "Name is taken.")))]
      (fields/register-field f :name {:validators [required]})
      (fields/change-field-value f :name "")
      (submit nil)
      (is (= [] @sent) "an invalid form does not send")
      (is (= "This field is required." (fields/get-field-display-error f :name)))
      (fields/change-field-value f :name " Atlas 2 ")
      (.then (submit nil)
             (fn []
               (is (= ["Atlas 2"] @sent))
               (is (= "Name is taken." (fields/get-form-display-error f)))
               (done))))))
```

Route tests are in [router.md](router.md#test-a-table).

These functions need neither React nor `xmlhttprequest`. Use them to pin the server's contract
and treat every other internal namespace as private. `result` is what `raw-execute` delivers.

| Function | Result |
| --- | --- |
| `(bangmod.http-api.sse/stream-url base-url uri path-params params)` | The URL a stream opens. |
| `(bangmod.http-api.sse/response-action status content-type reason)` | `:open`, `:reload-token`, `:session-over` or `:backoff`. |
| `(bangmod.http-api.retry/token-stale-401? result)` | Does this failure trigger a token refresh? |
| `(bangmod.http-api.retry/session-over-401? result)` | Is it any other 401? |
| `(bangmod.http-api.retry/reload-before-reopen? reason)` | True only for `"token-stale"`. |

## Older versions

What changes when upgrading **from** a version before the one named. If the app cannot upgrade,
the old behavior still applies.

| Before | Change |
| --- | --- |
| 0.3.0 | `execute` returned a channel. Replace takes on it with `raw-execute`. |
| 0.4.0 | `form/make-api` was removed. Use `fields/*` functions with the form first, and `create-form-submission` for the handler. The macro and `set-auth-token-injector!` did not exist. |
| 0.5.0 | The `:body` option and `set-unauthorized-handler!` did not exist. |
| 0.5.1 | The modules bring Reagent 2. A project pinned to Reagent 1 moves up. |
| 0.6.0 | Streams authenticate with the `Authorization` header, not `?access_token=`. Update the server and CORS. |
| 0.7.0 | Late HTTP answers could overwrite newer ones. Code that read two concurrent calls from one reaction needs a `raw-execute` channel for each. |
| 0.8.0 | `router/match-path` did not exist. |
| 0.9.0 | Streams shared one state per endpoint, and an HTTP reaction could start with an earlier answer. |
| 0.9.1 | Forms skipped `false` as if it were nil. |
| 0.10.0 | `reagent-datatable` did not exist. |
| 0.10.1 | `reagent-datatable` counted pages from 0. See [datatable.md](datatable.md#api). |

For 0.9.0:

- Remove atoms filled from `:on-message`, and any `:message-count`, `:error` or old value noted
  at mount to skip leftovers. Every reaction and handle now starts empty.
- Change `(nil? @stream)` to a `:message-count` test. Never compare counts across streams.
- A remounted HTTP view shows loading again, not the last answer.
- Shared SSE state is nil once no stream is open.

For 0.9.1:

- Before it, a box with an initial `true` could not be unticked on screen, and an initial
  `false` under `:default-value true` submitted `true`.
- An app that stays on an older version must keep `true` out of `:initial-values` and
  `:default-value`. Store it with `(fields/change-field-value f k true)` after `create-form`
  and read `:checked` from `get-raw-field-value`.
