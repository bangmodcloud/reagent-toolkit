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

(defn reset-fields
  "The `fields` of a form as nobody had touched them. Those in the map `registered` stay, as an
   input that does not render again would not bring its field back. A name that only ever had a
   value stored is gone, as it is not in a new form either. In the map `nested` are the groups
   and arrays. Their value is live and stays connected, for they reset what is in it."
  [fields registered nested]
  (into {}
        (for [[field-name field] fields
              :when (contains? registered field-name)]
          [field-name (if (contains? nested field-name)
                        (assoc field :error nil)
                        (assoc field :value nil :error nil :touched false))])))
