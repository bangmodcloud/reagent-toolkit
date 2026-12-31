# Sign in, sign out and refresh the token

Aliases: `http` = `bangmod.http-api.core`, `form` = `bangmod.form.core`, `router` = `bangmod.router.core`, `r` = `reagent.core`, `a` = `clojure.core.async`.
Uses: `request` and `outcome` from [commands.md](../http-api/commands.md), `required`, `text-field` and `submit-area` from [basic-form.md](../form/basic-form.md).

The session code of an app with a login: sign in, sign out, token refresh, the return to where the
person was, and the check for an existing session at boot. Copy it as it stands.
[startup.md](startup.md) has the `init!` and the root component that run it.

It assumes that the server keeps the session in a refresh cookie, answers login and refresh with
`{"token": "…"}`, and ends the session on logout with a 204. Adapt all three.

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

## Rules

- **Register the hooks once at startup, before the first request.** They are
  `(http/set-auth-token-provider! (fn [] @token))`,
  `(http/set-token-stale-handler! refresh-token!)` and
  `(http/set-unauthorized-handler! session-over!)`. Without them no request carries the token and
  no 401 reaches this code. Then call `(check-session!)`, after `router/start!`. The contract of
  each hook is in [auth.md](../http-api/auth.md).
- Register routes named `:login` and `:home`. `at-login?` and the `navigate!` calls use them. An
  unknown name raises no error and gives the path `""`.
- A 401 whose JSON body has `"reason": "token-stale"` runs `refresh-token!`, then the request is
  sent once more. Every other 401, **a rejected login included**, runs `session-over!`, and the
  caller still gets the failure. `at-login?` keeps a rejected login from overwriting `return-to`.
- `refresh-token!` completes even when the refresh fails, and then leaves the token alone, so a
  network error does not sign the person out. A refused refresh is a 401 and reaches
  `session-over!` by itself. A stale handler that throws, or whose channel never delivers or
  closes, leaves every request that waits for the refresh hanging.
- **The refresh endpoint must never answer `token-stale`.** The refresh request carries the stale
  token too, and that answer would wait for the refresh it is part of, so every waiting caller
  hangs. The server must ignore the `Authorization` header there.
- `token` is a plain atom because `execute` reads it during render. A Reagent atom would re-render
  every view on each refresh. Render from `session` instead.
- Refresh and logout send the JSON body `null`. Add `:params {}` if the server wants an object.
- Mount pages only while `:status` is `:in`, or on a public route. The root component in
  [startup.md](startup.md) decides that. A page mounted earlier sends requests without a token.

## Signing out

`end-session!` only makes this tab forget its token. It does **not** end the server session: the
refresh cookie still works, so a reload signs the person in again, and tokens already issued
stay valid until the server revokes them or they expire. So `logout-button` waits for the server
and keeps the person signed in, with an error, if the request fails. What a successful logout
revokes is the server's contract. Check it. An empty 200 counts as a failed request under the
default `:json` response format, so the server must answer 204 or send a JSON body.

## Changing the user

- Only a reaction **created after** the change is free of the previous user's data. One that
  stays mounted keeps its last `:data` until a new answer arrives, and also when that request
  fails. An open stream keeps the identity it connected with.
- So remount every owner when the session changes. The root component does it with one key, the
  `:id` of `session`: `^{:key (or id "signed-out")} [:main …]`. Keep the header, menus and other
  views of user data inside that element. Close streams owned outside components yourself.
- Remounting does not clear shared endpoint state. `get-data-reaction` and the app-db mirror
  still hold the previous user's HTTP answers, and so do the slots of `bangmod.graphql-api`, except
  those of subscriptions with a `:query-id`. If the app reads those, replace the `navigate!` after a successful logout with
  `(js/window.location.assign "/login")`. For GraphQL see [auth.md](../graphql-api/auth.md).

## Check

- A wrong password shows its error on the form and stays on `/login`.
- A logout that the server refuses keeps the person signed in and shows the error.
- After a sign-in as another user, no page, header or stream shows the previous user's data.
