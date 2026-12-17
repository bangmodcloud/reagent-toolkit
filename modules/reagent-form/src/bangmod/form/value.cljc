(ns bangmod.form.value
  "Which of a field's values counts. Kept free of reagent so it can be unit-tested under
   `:node-test`, like `bangmod.form.submission`.")

(defn first-some
  "The first of `values` that is not nil, or nil. Unlike `or` it keeps `false`, which is a
   real answer: an unticked checkbox."
  [& values]
  (first (filter some? values)))

(defn current
  "What a field holds: its stored value, else the form's `initial-value` for it, else its
   `:default-value`."
  [{:keys [value default-value]} initial-value]
  (first-some value initial-value default-value))
