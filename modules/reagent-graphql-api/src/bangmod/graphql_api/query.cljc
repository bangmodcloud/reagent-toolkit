(ns bangmod.graphql-api.query
  "The query strings of an API spec. Pure, so they are unit-tested under `:node-test`.

   One query is a vector: its name, an optional map of options, then its fields.

     [:user {:fn-args [:id :ID!]}
      [:_props :id :name]
      [:address [:_props :city]]
      [:contacts [:_on :Person [:_props :email]]]]

   A field is a vector of the same form, without options. Two names are special: `:_props`
   lists fields that have no fields of their own, and `:_on` is an inline fragment, the type
   first.

   Options of a query:
     :fn-args  - its variables, each a name followed by its GraphQL type
     :alias-of - the server's name for it, when this query is a second one for the same field:
                 `:colleague {:alias-of :user}` asks for `colleague: user(…)`
     :timeout  - how long `execute` and `raw-execute` wait for its answer, in ms

   A mistake in a spec throws here, so `make-api` reports it, and not the server at the first
   call."
  (:require [clojure.string :as str]))

(defn- parse [spec]
  (when-not (coll? spec)
    (throw (ex-info "Query spec must be a collection" {:query spec})))
  (let [[field-name & more] spec
        options? (map? (first more))]
    {:field-name field-name
     :options    (when options? (first more))
     :fields     (if options? (rest more) more)}))

(defn- mistake! [query-name field-name problem]
  (throw (ex-info (str "graphql-api: " (if (= query-name field-name)
                                         (str "the query " query-name)
                                         (str "the field " field-name " of the query " query-name))
                       " has " problem)
                  {:query query-name :field field-name})))

(defn- spaces [n]
  (str/join (repeat n " ")))

(defn- block
  "`fields` in braces, closed at `indent`. Each is written by `write`, `depth` deeper."
  [write fields indent depth]
  (str "{\n" (str/join (map #(write % (+ depth indent)) fields)) (spaces indent) "}"))

(defn- field-string
  "A field below the top of the query `query-name`."
  [query-name spec indent]
  (let [{:keys [field-name options fields]} (parse spec)
        write #(field-string query-name %1 %2)]
    (when (seq (:fn-args options))
      (mistake! query-name field-name ":fn-args. Only the query itself can take arguments."))
    (when (:alias-of options)
      (mistake! query-name field-name ":alias-of. Only the query itself can have an alias."))
    (when (:timeout options)
      (mistake! query-name field-name ":timeout. Only the query itself can have one."))
    (cond
      (= :_props field-name)
      (str/join (map #(str (spaces indent) (name %) "\n") fields))

      (= :_on field-name)
      (str (spaces indent) "... on " (name (first fields)) " "
           (block write (rest fields) indent 2) "\n")

      (empty? fields)
      (str (spaces indent) (name field-name) "\n")

      :else
      (str (spaces indent) (name field-name) " " (block write fields indent 2) "\n"))))

(defn- arguments [write fn-args]
  (str "(" (str/join ", " (map write (partition 2 fn-args))) ")"))

(defn query-string
  "One operation, named like the query. `query-type` is :query, :mutation or :subscription.
   Throws for a field below the top that has options, and for an argument without a type."
  [query-type spec]
  (let [{:keys [field-name options fields]} (parse spec)
        {:keys [fn-args alias-of]} options
        args? (seq fn-args)]
    (when (odd? (count fn-args))
      (mistake! field-name field-name
                (str "an odd number of items in :fn-args, " (pr-str fn-args)
                     ". Each argument is a name followed by its type.")))
    (str (name query-type) " " (name field-name)
         (when args?
           (arguments (fn [[arg type]] (str "$" (name arg) ": " (name type))) fn-args))
         " {\n  "
         (name field-name) (when alias-of (str ": " (name alias-of)))
         (when args?
           (arguments (fn [[arg _]] (str (name arg) ": $" (name arg))) fn-args))
         (when (seq fields)
           (str (when-not args? " ")
                (block #(field-string field-name %1 %2) fields 2 2)))
         "\n}\n")))

(defn query-strings
  "Query name -> query string, for the queries of one type."
  [query-type specs]
  (into {} (map (juxt first #(query-string query-type %))) specs))

(defn call-options
  "Query name -> what sending it takes besides its text: its `:timeout-ms`, if the spec has one, and
   whether it has an `:accessToken` argument."
  [specs]
  (into {}
        (map (fn [spec]
               (let [{:keys [field-name options]} (parse spec)
                     {:keys [fn-args timeout]}    options]
                 [field-name {:timeout-ms timeout
                              :token?     (contains? (set (take-nth 2 fn-args)) :accessToken)}])))
        specs))

(defn- label
  "Not `name`, which would fail for the nil of a misspelled binding."
  [x]
  (if (keyword? x) (name x) (pr-str x)))

(defn- listed [query-types word]
  (let [names (map name query-types)]
    (if (next names)
      (str (str/join ", " (butlast names)) " " word " " (last names))
      (first names))))

(defn- not-found! [api-name query-types query-name]
  (throw (ex-info (str (str/capitalize (listed query-types "or")) " not found: " (label query-name)
                       " in API: " (label api-name))
                  {:api-name   api-name
                   :query-type (if (next query-types) query-types (first query-types))
                   :query-name query-name})))

(defn ensure-declared
  "Throws unless `queries`, api name -> query type -> query name -> query string, has this one."
  [queries api-name query-type query-name]
  (when-not (get-in queries [api-name query-type query-name])
    (not-found! api-name [query-type] query-name)))

(def query-types [:query :mutation :subscription])

(defn declared-type
  "The one of `wanted`, a list of query types, under which `queries` has `query-name`. Throws when
   there is none, and when there are several, as only the caller knows which one is meant."
  [queries api-name wanted query-name]
  (let [types-of (fn [candidates]
                   (filterv #(get-in queries [api-name % query-name]) candidates))
        [found & others :as all-found] (types-of wanted)
        elsewhere (first (types-of query-types))
        fail!     (fn [& text]
                    (throw (ex-info (apply str (label query-name) " in API: " (label api-name) text)
                                    {:api-name api-name :query-name query-name})))]
    (cond
      others    (fail! " is declared as a " (listed all-found "and") ". Pass {:type " found
                       "} to say which one is meant, or rename one of them with :alias-of.")
      found     found
      elsewhere (fail! " is a " (name elsewhere) ", not a " (listed wanted "or")
                       ". Use execute for it.")
      :else     (not-found! api-name wanted query-name))))
