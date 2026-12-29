(ns bangmod.datatable.rows
  "Fetching the rows from what a table's `:data` holds, and giving a rendered row its React key.
   Kept free of reagent so it can be unit-tested under `:node-test`."
  (:require [bangmod.datatable.check :as check]))

(defn- rows? [x]
  (and (coll? x) (not (map? x))))

(defn- key-of-rows [x]
  (when (map? x)
    (some (fn [[k v]] (when (and (keyword? k) (rows? v)) k)) x)))

(defn- example-fetcher
  "A fetcher for an error message about `x`, which is not rows but was taken for them in `value`.
   One that finds the rows in `value`, if there are any. A map with `:data` or `:success?` is
   taken for a response of reagent-http-api, which this module does not depend on."
  [x value]
  (let [response? (and (map? value) (or (contains? value :data) (contains? value :success?)))
        body      (when response? (:data value))]
    (cond
      (key-of-rows body)
      (str "#(" (key-of-rows body) " (:data %))")

      ;; Also when there is no body, as after a failed request: the next one may have rows.
      (and response? (or (identical? x value) (nil? body) (rows? body)))
      "#(:data %)"

      response?     "#(:items (:data %))"
      (rows? value) "identity"
      :else         (str "#(" (or (key-of-rows value) :items) " %)"))))

(defn fetch
  "The rows in `value`, what a table's `:data` holds, as a vector: what `fetcher` returns for
   it. nil is no rows, both for `value`, which `fetcher` is not called with, and from `fetcher`.
   Anything else that is not rows is refused, as an empty table would hide the mistake. Not lazy,
   so whatever `fetcher` derefs is dereferenced here."
  [value fetcher]
  (if (nil? value)
    []
    (let [rows (fetcher value)]
      (if (or (nil? rows) (rows? rows))
        (vec rows)
        (throw (ex-info (str "datatable: the rows must be a collection, such as a vector of maps,"
                             " but got " (check/describe rows) ". Give dtable/create a"
                             " :row-fetcher that returns them, e.g. {:row-fetcher "
                             (example-fetcher rows value) "}")
                        {:received rows}))))))

(defn- own-key
  "The React key an element already has, read from the places Reagent reads it."
  [element]
  (let [k (:key (meta element))]
    (if (some? k)
      k
      (let [tag   (nth element 0 nil)
            props (nth element (if (#{:> :f> :r>} tag) 2 1) nil)]
        (cond
          (map? props) (:key props)
          #?@(:cljs [(and (= :r> tag) (some? props)) (unchecked-get props "key")]))))))

(defn with-key
  "`element` with a React key, unless it has its own or cannot take one: nil from a `when`,
   or a seq. The key is the row's, or its `index` when that is nil. An index is marked as
   one, so that it cannot equal another row's id."
  [element row-key index]
  (if (and (vector? element) (nil? (own-key element)))
    (vary-meta element assoc :key (if (some? row-key) row-key (str "index-" index)))
    element))
