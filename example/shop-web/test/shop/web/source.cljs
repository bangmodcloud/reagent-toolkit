(ns shop.web.source
  "The app's own source as data, for the tests that judge its shape."
  (:require [cljs.tools.reader :as reader]
            [cljs.tools.reader.reader-types :as reader-types]
            [clojure.string :as str]))

(def ^:private fs (js/require "fs"))

(def ^:private root "src/shop/web")

(defn- files-under [directory]
  (mapcat (fn [entry]
            (let [path (str directory "/" entry)]
              (cond
                (.isDirectory (.statSync fs path)) (files-under path)
                (re-find #"\.clj[sc]$" entry) [path])))
          (.readdirSync fs directory)))

(defn- read-forms [text]
  (binding [reader/*alias-map* identity
            reader/*default-data-reader-fn* (fn [_ value] value)]
    (let [source (reader-types/string-push-back-reader text)
          options {:eof ::eof :read-cond :allow :features #{:cljs}}]
      (doall (take-while #(not= ::eof %) (repeatedly #(reader/read options source)))))))

(defn parse
  "`{path text}` as `[[path forms] …]`, the shape `tree` has."
  [texts]
  (for [[path text] texts]
    [path (read-forms text)]))

(defn tree
  "Every source file of the app with its top-level forms."
  []
  (parse (for [path (files-under root)]
           [path (.readFileSync fs path "utf8")])))

(defn- requires [forms]
  (let [ns-form (first (filter #(and (seq? %) (= 'ns (first %))) forms))]
    (mapcat rest (filter #(and (seq? %) (= :require (first %))) ns-form))))

(defn required
  "The namespaces a file requires."
  [forms]
  (set (map #(if (vector? %) (first %) %) (requires forms))))

(defn aliases
  "`{alias namespace}` of a file."
  [forms]
  (into {}
        (keep (fn [[lib & options]]
                (when-let [alias (:as (apply hash-map options))]
                  [alias lib])))
        (filter vector? (requires forms))))

(defn ns->file [lib]
  (str "src/" (-> (str lib) (str/replace "." "/") (str/replace "-" "_")) ".cljs"))

(defn file->ns [path]
  (-> path (str/replace #"^src/|\.cljs$" "") (str/replace "/" ".") (str/replace "_" "-") symbol))

(defn route-table
  "The table a `routes.cljs` defines, its components still symbols."
  [forms]
  (last (first (filter #(and (seq? %) (= '(def routes) (take 2 %))) forms))))

(defn route-leaves
  "Every `[route component]` of a table."
  [table]
  (cond
    (and (vector? table) (keyword? (first table))) [table]
    (vector? table) (route-leaves (second table))
    (map? table) (mapcat route-leaves (vals table))))
