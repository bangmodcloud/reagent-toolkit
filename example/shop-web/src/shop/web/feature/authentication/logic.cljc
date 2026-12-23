(ns shop.web.feature.authentication.logic)

(defn admin?
  "Does the decoded token say this person is an admin?"
  [user]
  (boolean (some #{"ADMIN"} (:roles user))))

(defn url-args
  "The `url-for` arguments that lead back to `route`, a `match-path` result."
  [{:keys [handler route-params query-params]}]
  (cond-> (into [handler] cat route-params)
    (seq query-params) (conj {:query query-params})))
