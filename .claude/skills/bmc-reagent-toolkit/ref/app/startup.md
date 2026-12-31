# Start an app that has a login

Aliases: `http` = `bangmod.http-api.core`, `router` = `bangmod.router.core`, `views` = `bangmod.router.views`, `dom` = `reagent.dom.client`.
Uses: `session`, `token`, `return-to`, `here`, `check-session!`, `refresh-token!`, `session-over!`, `login-page` and `logout-button` from [session.md](session.md), which has a `Uses:` line of its own.

The startup order, the root component that decides what a signed-out person sees, and `init!`. An
app without a login needs only [startup.md](../router/startup.md) of the router.

```clojure
(defn home [] [:a {:href (router/url-for :projects/detail :id 42)} "Project 42"])
(defn new-project [] [:h1 "New project"])
(defn project-page [] [:h1 "Project " (:id @router/atom-params)])
(defn not-found [] [:h1 "Page not found"])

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

The four pages stand for the app's own. Pages get no arguments. They read the route from
`@router/atom-params`.

## What shows for each session state

| Session check | Protected URL | `/login` |
| --- | --- | --- |
| Running | "Checking your session…" | "Checking your session…" |
| Token received | The page | Goes to `return-to` or `:home` |
| 401 | Goes to `/login` and comes back after signing in | The login form |
| Network error, 5xx, or no token in the answer | "Try again". **No page mounts and no request goes out without a token** | The login form |
| Signed out, then the Back button | A "Sign in" link | The login form |

Add other pages that need no session to `public-route?`. The router has no guard or redirect
hook, so `app` is the place that decides.

## The order and why

1. Endpoints, before `init!` runs. `http/defapi` registers when its namespace loads, so the
   startup namespace must require every endpoint namespace. A missing one throws
   `Endpoint not found` at the first call.
2. Auth hooks, before the first request. Without the provider the request carries no token.
   Without the unauthorized handler a 401 on the session check shows "Could not check your
   session." instead of the login page. An app with GraphQL calls `graphql-api/set-auth-provider!`
   and then `graphql-api/make-api` here too, see [auth.md](../graphql-api/auth.md).
3. Every route table. With one table per feature, call `router/register-routes` for each.
4. `router/start!`. It matches the current URL, so a table registered later does not apply to
   the URL the app opened on.
5. `check-session!`. It can navigate, so it comes after `start!`.
6. `render!`. If `views/matched-route-panel` renders before `start!` has run, it throws.

## Rules

- **Call `init!` once**, as the build's `:init-fn`: `:modules {:main {:init-fn app.core/init!}}`.
  The page must hold `<div id="app"></div>` by then. A second call registers the tables again,
  which throws `Duplicate route registration` in a development build.
- Only `render!` carries `^:dev/after-load`. A hot reload then renders again without registering
  or starting anything twice. A table holds the page functions it was given, so reload the page
  after editing a table or a page function itself.
- Keep the `^{:key …}` on `[:main …]` and keep the header, menus and every other view of user
  data inside it. The session `:id` is new for every sign-in, so the key remounts them all. A
  view outside it keeps the previous user's data until a new answer arrives, and also when
  that request fails.
- Keep `[views/matched-route-panel]` out of the `:checking` and `:unknown` branches. A page that
  mounts there sends its requests without a token.
- A deep link works on reload only if the server answers every app path with the app's HTML.
  Under shadow-cljs set `:push-state/index "index.html"` in `:dev-http`.
- If the app reads endpoint state from app-db at `[:_http-api :data]`, also call `(http/init)`
  once in `init!`.

## Check

- Walk every row of the table above, at a protected URL and at `/login`.
- Sign in from a deep link such as `/projects/42` and land on it again.
- Sign out, sign in as another user, and look for the first user's data.
