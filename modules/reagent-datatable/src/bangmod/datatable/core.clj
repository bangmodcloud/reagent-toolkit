(ns bangmod.datatable.core
  "Macro half of `bangmod.datatable.core`; `core.cljs` pulls it in with `:require-macros`, so
   `[bangmod.datatable.core :as dtable]` gives `dtable/table-rows` and
   `dtable/serverside-data` with nothing extra."
  (:require [cljs.analyzer :as ana]
            [clojure.string :as str]))

(defn- row-binding?
  "`[row]` or `[row index]`. The binding becomes the parameters of a `fn`, which would take
   `[& rows]` without complaint and mean something else."
  [binding]
  (and (vector? binding)
       (<= 1 (count binding) 2)
       (not-any? #{'&} binding)
       (let [[row index] binding]
         (and (or (simple-symbol? row) (map? row) (vector? row))
              (or (= 1 (count binding)) (simple-symbol? index))))))

(defmacro table-rows
  "The rows of `table`'s current page, `body` rendered once for each. Goes inside `:tbody`:

     [:tbody
      (dtable/table-rows table [{:keys [name age]}]
        [:tr [:td name] [:td age]])]

   The binding is `[row]` or `[row index]`. `row` may destructure. `index` is the row's
   position in the whole data set, not on the page.

   Every row gets a React key from the table's `:row-key`, unless the body sets one, in
   metadata or in props. The body runs as part of the calling component's render, so what it
   derefs updates that component."
  [table binding & body]
  (when-not (row-binding? binding)
    (throw (ex-info (str "table-rows expects a binding vector of [row] or [row index], where "
                         "row may destructure and index is a symbol, got " (pr-str binding))
                    {:binding binding})))
  (let [[row index] binding]
    `(render-rows ~table (fn [~row ~(or index (gensym "index"))] ~@body))))

(defn- not-a-function-call
  "What `form` is instead of a call of a function, or nil when it is one."
  [env form]
  (let [f (when (seq? form) (first form))]
    (cond
      (not (or (symbol? f) (seq? f)))  (pr-str form)
      (seq? f)                         nil
      (contains? ana/specials f)       (str "the special form `" f "`")
      (= "deref" (name f))             "a deref"
      (some? (ana/get-expander f env)) (str "the macro `" f "`")
      (or (str/starts-with? (name f) ".")
          (str/ends-with? (name f) ".")) (str "the interop form `" f "`"))))

(defmacro serverside-data
  "Data for `create` that the server cuts into pages. `call` is a function call that loads one
   page and returns something to deref, as `bangmod.http-api.core/execute` does:

     (r/with-let [pagination (dtable/create-pagination {:page 0 :page-size 10})
                  users      (dtable/serverside-data
                               (http/execute :users :all {:params @pagination}))
                  table      (dtable/create {:data        users
                                             :row-fetcher #(:data %)
                                             :pagination  pagination})]
       …)

   The call is made when a component first shows the data, and again whenever its arguments
   change, for as long as one does. Only what the arguments deref is followed, not what the
   function reads. When something besides the pagination changes them, the table goes back to
   the first page.

   Derefs to nil until the first answer, then to what the latest answer was, with
   `:loading? true` while a newer one is awaited. For requests, not for SSE endpoints: each call
   would open another stream."
  [call]
  (when-let [got (not-a-function-call &env call)]
    (throw (ex-info (str "serverside-data expects a function call, such as (http/execute :users"
                         " :all {:params @pagination}), got " got ". Put anything else into a"
                         " function of your own, and pass it what the data depends on.")
                    {:form call})))
  (let [[f & args] call]
    `(load-pages (fn [] [~@args])
                 (fn [args#] (apply ~f args#)))))
