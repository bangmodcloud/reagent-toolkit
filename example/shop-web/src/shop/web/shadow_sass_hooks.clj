(ns shop.web.shadow-sass-hooks
  "The stylesheet as part of the shadow-cljs build.")

(defonce ^:private watcher (atom nil))

(defn- sass ^Process [& args]
  (-> (ProcessBuilder. ^java.util.List
                       (into ["node" "node_modules/sass/sass.js" "--load-path=node_modules" "--quiet-deps"]
                             args))
      (.inheritIO)
      (.start)))

(defn- watch! [files]
  (let [^Process started (sass "--watch" "--style=expanded" files)
        [^Process previous] (reset-vals! watcher started)]
    (when previous (.destroy previous))
    (.addShutdownHook (Runtime/getRuntime) (Thread. ^Runnable #(.destroy started)))))

(defn compile-sass
  "Build hook: compiles `source` to `output` and fails the build when it does not compile. A dev
   build goes on recompiling it on change until the build process ends."
  {:shadow.build/stage :configure}
  [build-state source output]
  (let [files (str source ":" output)
        dev? (= :dev (:shadow.build/mode build-state))
        exit (.waitFor (sass (if dev? "--style=expanded" "--style=compressed") files))]
    (when-not (zero? exit)
      (throw (ex-info "The stylesheet does not compile" {:source source :exit exit})))
    (when dev? (watch! files))
    build-state))
