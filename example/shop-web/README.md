# shop-web

The browser side of a small online shop: sign in, a catalog with live stock, orders that follow
themselves to the door, and the admin's view of them all. ClojureScript on
[shadow-cljs](https://github.com/thheller/shadow-cljs), reagent on React 19, a little re-frame, and
[reagent-toolkit](https://github.com/bangmodcloud/reagent-toolkit) for forms, HTTP and routes.

## Run

It requires a compatible `shop-api` backend on port 3014. The backend is external
to this repository, so have it running before starting the browser app.

| What | Command | Port |
|---|---|---|
| Install | `npm install` | |
| The app, rebuilt on save | `npm run dev` | 3010 (nREPL 3012, shadow-cljs 3013) |
| The tests, in node | `npm test` | |
| The tests, in a browser | `npx shadow-cljs watch browser-test` | 3011 |
| Lint | `clj-kondo --lint src test` | |
| A release build | `npm run build` | |

The release build is `resources/public/`: `index.html`, `js/compiled/app.js` and
`css/compiled/index.css`. Serve `index.html` for every path that is not a file.

## Configure

| Variable | Sets |
|---|---|
| `API_BASE_URL` | where the API is, read when the app is built; `http://localhost:3014` by default |

The API must list this app's origin in its `ALLOWED_ORIGINS`.

## The screens

| URL | Route | Who |
|---|---|---|
| `/login` | `:login` | anyone; sign in or create an account |
| `/` | `:catalog` | signed in; an admin also creates and restocks items |
| `/orders` | `:orders` | signed in; their own orders |
| `/orders/:id` | `:order-detail` | signed in; pay, cancel, follow the shipment |
| `/admin/orders` | `:admin-orders` | an admin; ship and deliver |

## Know before changing it

- **What the server says is read from a stream, never copied.** A screen opens its stream where it
  mounts, reads `(:data @handle)`, nil until the first frame, and closes it where it unmounts. A
  component that shows one order is keyed by its id, so another order gets a stream of its own.
- **Every command is a form submission** through `common.command`. The answer to a placed order is
  only "accepted": the order itself says later, on its stream, whether there was stock.
- **The tests read the source too.** `view_guard_test` and `routes_registry_test` fail on a
  component that keeps its own state, a stream nobody closes, a request sent around
  `common.command`, or a route nobody can reach.
