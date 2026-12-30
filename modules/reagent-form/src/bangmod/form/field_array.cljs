(ns bangmod.form.field-array
  (:require [bangmod.form.api :as api]
            [bangmod.form.form :as form]
            [reagent.core :as r]
            [reagent.ratom :as ra]))

(defn create-field-array-form
  [initial-values]
  (let [form (form/create-form {:initial-values initial-values})]
    form))

(def FieldArray
  (fn [{:keys [form name element-removal-strategy]} _]
    (let [a-field-array-forms (r/atom [])
          a-field-array-form-size (ra/make-reaction (fn []
                                                      (count @a-field-array-forms)))
          a-added-array-form-count (r/atom 0)
          a-deleted-nths (r/atom [])
          ;; Every row form by its n, the removed ones included.
          a-forms-by-n (atom [])
          ;; The rows that a reset makes know their fields only once they have rendered. Until the
          ;; first one registers, which is never while the array is off screen, the form that a row
          ;; replaces answers for it.
          a-replaced-forms (r/atom {})
          answering-form (fn [form]
                           (get @a-replaced-forms form form))
          answer-once-registered (fn [^form/ReagentForm form]
                                   (add-watch (.-a-fields form) ::registered
                                              (fn [k a-fields _ _]
                                                (remove-watch a-fields k)
                                                (swap! a-replaced-forms dissoc form))))
          form (if (keyword? form)
                 (form/get-form form)
                 form)
          element-removal-strategy (or element-removal-strategy :both)
          _ (when-not (some #(= element-removal-strategy %) [:both :element-only])
              (throw (js/Error. (str "Unsupported element-removal-strategy " element-removal-strategy))))
          validator (fn [_]
                      (let [errors (map (fn [form]
                                          (api/validate-all-fields (answering-form form)))
                                        @a-field-array-forms)
                            errors (filter (fn [error] (-> error nil? not))
                                           errors)]
                        (if (empty? errors)
                          nil
                          (first errors))))
          _ (api/register-field form name {:validators [validator]})
          a-value (ra/make-reaction (fn []
                                      (vec (map (fn [form]
                                                  (api/get-form-values (answering-form form)))
                                                @a-field-array-forms))))
          _ (api/change-field-value form name a-value)
          a-filtered-initial-values  (ra/make-reaction (fn []
                                                         (let [parent-initial-values (get-in (api/get-initial-values form) [name] [])]
                                                           (if (= :both element-removal-strategy)
                                                             (reduce (fn [acc v]
                                                                       (concat
                                                                         (take v acc)
                                                                         (drop (inc v) acc)))
                                                                     parent-initial-values
                                                                     @a-deleted-nths)
                                                             parent-initial-values))
                                                         ))
          remove-fn (fn [index]
                      (swap! a-deleted-nths (fn [old-value]
                                              (concat old-value [index])))
                      (swap! a-field-array-forms (fn [old-value]
                                                   (concat (subvec (vec old-value) 0 index)
                                                           (subvec (vec old-value) (inc index))))))
          create-row-form (fn [n]
                            (create-field-array-form
                              (ra/make-reaction (fn []
                                                  (let [deleted-nths @a-deleted-nths
                                                        actual-n (reduce (fn [acc v]
                                                                           (if (<= v acc)
                                                                             (dec acc)
                                                                             acc))
                                                                         n
                                                                         deleted-nths)
                                                        filtered-initial-values  @a-filtered-initial-values]
                                                    (nth filtered-initial-values actual-n {}))))))
          add-fn (fn [& args]
                   (swap! a-field-array-forms (fn [old-value]
                                                (let [n @a-added-array-form-count
                                                      _ (swap! a-added-array-form-count inc)
                                                      form (create-row-form n)
                                                      _ (swap! a-forms-by-n conj form)]
                                                  (let [[v] args]
                                                    (when (and (-> v nil? not) (map? v))
                                                      (doseq [vk (keys v)]
                                                        (api/change-field-value form vk (get v vk)))))
                                                  (concat old-value [form])))))
          ;; Answers for a row that has never been on screen, with its initial entry as it is.
          create-entry-form (fn [n]
                              (let [form (create-row-form n)]
                                (doseq [k (keys (api/get-initial-values form))]
                                  (api/register-field form k {}))
                                form))
          reset-fn (fn []
                     (let [old-forms (mapv answering-form @a-forms-by-n)]
                       (run! api/reset-form old-forms)
                       (reset! a-deleted-nths [])
                       (let [size (count @a-filtered-initial-values)
                             forms (mapv create-row-form (range size))]
                         (reset! a-added-array-form-count size)
                         (reset! a-forms-by-n forms)
                         (reset! a-replaced-forms
                                 (zipmap forms (map #(or (get old-forms %) (create-entry-form %))
                                                    (range size))))
                         (run! answer-once-registered forms)
                         (reset! a-field-array-forms forms))))
          _ (api/-set-nested-reset form name reset-fn)
          ]
      (fn [_ render]
        (let []
          [:<>
           (let [form-size @a-field-array-form-size
                 initial-value-size (count  @a-filtered-initial-values)
                 diff (- initial-value-size form-size)]
             (when (> diff 0)
               (dotimes [n diff]
                 (add-fn))))
           (render add-fn remove-fn @a-field-array-forms)]
          )))))


