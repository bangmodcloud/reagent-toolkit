(ns bangmod.datatable.calls
  "When the call that loads a page has to be made again, and when it goes back to the first
   page. Kept free of reagent so it can be unit-tested under `:node-test`.

   A log is nil until the first call. After that it is a map:
     :sent       - the arguments of the latest call
     :seen       - the arguments as last looked at
     :pagination - the pagination as it was then
     :filtered?  - whether something besides the pagination changed them since that call")

(defn sent
  "The log after a call with `args`."
  [args pagination]
  {:sent args :seen args :pagination pagination :filtered? false})

(defn look
  "The log after a look at the arguments as they are now. A difference is the pagination's doing
   if that has changed as well since the last look. So look right before and right after every
   change of the pagination, and whatever is found at any other time comes from a filter."
  [log args pagination]
  (when log
    (assoc log
           :seen       args
           :pagination pagination
           :filtered?  (and (not= args (:sent log))
                            (or (:filtered? log)
                                (and (not= args (:seen log))
                                     (= pagination (:pagination log))))))))

(defn due?
  "Whether the call has to be made: there was none yet, or its arguments have changed since."
  [log]
  (or (nil? log) (not= (:sent log) (:seen log))))
