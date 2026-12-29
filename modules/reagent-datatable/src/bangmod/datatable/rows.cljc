(ns bangmod.datatable.rows
  "Fetching the rows and their number from what a table's `:data` holds, and giving a rendered
   row its React key.
   Kept free of reagent so it can be unit-tested under `:node-test`."
  (:require [bangmod.datatable.check :as check]))

(defn- rows? [x]
  (and (coll? x) (not (map? x))))

(defn- key-of-rows [x]
  (when (map? x)
    (some (fn [[k v]] (when (and (keyword? k) (rows? v)) k)) x)))

(defn- code-for-rows
  "Code for an error message about `x`, which a fetcher returned for `value`: what finds the
   rows in `value`, as `%`, if there are any. A map with `:data` or `:success?` is taken for a
   response of reagent-http-api, which this module does not depend on."
  [x value]
  (let [response? (and (map? value) (or (contains? value :data) (contains? value :success?)))
        body      (when response? (:data value))]
    (cond
      (key-of-rows body)
      (str "(" (key-of-rows body) " (:data %))")

      ;; Also when there is no body, as after a failed request: the next one may have rows.
      (and response? (or (identical? x value) (nil? body) (rows? body)))
      "(:data %)"

      response?     "(:items (:data %))"
      (rows? value) "%"
      :else         (str "(" (or (key-of-rows value) :items) " %)"))))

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
        (let [code (code-for-rows rows value)]
          (throw (ex-info (str "datatable: the rows must be a collection, such as a vector of"
                               " maps, but got " (check/describe rows) ". Give dtable/create a"
                               " :row-fetcher that returns them, e.g. {:row-fetcher "
                               (if (= "%" code) "identity" (str "#" code)) "}")
                          {:received rows})))))))

(defn fetch-total
  "The number of records in `value`, or nil when it is not known: what `fetcher` returns for it.
   `one-page?` says that the rows in `value` are one page of them, so that counting those would
   be another mistake."
  [value fetcher one-page?]
  (when (some? value)
    (let [total (fetcher value)]
      (if (or (nil? total) (and (integer? total) (not (neg? total))))
        total
        (throw (ex-info (str "datatable: the total must be an integer from 0, or nil when it is"
                             " not known, but got " (check/describe total)
                             (when (rows? total)
                               (if one-page?
                                 (str ". These are the rows of one page. Take the number that the"
                                      " server sent, e.g."
                                      " {:total-fetcher #(get-in % [:data :page :totalElements])}")
                                 (let [code (code-for-rows total value)]
                                   (str ". Count the rows, e.g. {:total-fetcher "
                                        (if (= "%" code) "count" (str "#(count " code ")"))
                                        "}")))))
                        {:received total}))))))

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
