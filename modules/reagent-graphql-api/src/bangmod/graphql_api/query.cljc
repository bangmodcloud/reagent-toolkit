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

(defn ensure-declared
  "Throws unless `queries`, api name -> query type -> query name -> query string, has this one."
  [queries api-name query-type query-name]
  (when-not (get-in queries [api-name query-type query-name])
    ;; not `name`, which would fail for the nil of a misspelled binding
    (let [label #(if (keyword? %) (name %) (pr-str %))]
      (throw (ex-info (str (str/capitalize (name query-type)) " not found: " (label query-name)
                           " in API: " (label api-name))
                      {:api-name api-name :query-type query-type :query-name query-name})))))
