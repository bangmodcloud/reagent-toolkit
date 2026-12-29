(ns bangmod.datatable.check
  "Error messages for what callers pass in. The mistakes caught this way, a string from a
   `:select` or a reaction in place of a table, would otherwise show up as an empty or wrong
   page. Kept free of reagent so it can be unit-tested under `:node-test`.")

(defn describe
  "`x` for an error message, cut short: it may be every row there is."
  [x]
  (if (map? x)
    (str "a map with the keys " (pr-str (vec (take 10 (keys x)))))
    (let [s (pr-str x)]
      (if (< 80 (count s)) (str (subs s 0 80) "…") s))))

(defn check
  "`x` if it is what `what` describes."
  [valid? what x]
  (if valid?
    x
    (throw (ex-info (str "datatable: expected " what ", got " (describe x)) {:received x}))))
