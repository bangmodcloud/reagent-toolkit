(ns shop.web.view-guard-test
  "What a view, an event namespace and a route table may be, enforced over the source read as forms.
   Every rule has a twin that shows it can fail, and the one list of exceptions a pawl that refuses
   an entry nothing needs any more."
  (:require [cljs.test :refer-macros [deftest is]]
            [clojure.string :as str]
            [shop.web.source :as source]))

(defn- feature-file? [file] (str/includes? file "/feature/"))
(defn- component-file? [file] (str/includes? file "/web/component/"))
(defn- page-file? [file] (boolean (re-find #"/feature/[^/]+/view_[^/]+\.cljs$" file)))
(defn- fragments-file? [file] (boolean (re-find #"/feature/[^/]+/view\.cljs$" file)))
(defn- event-file? [file] (boolean (re-find #"/feature/[^/]+/event\.cljs$" file)))
(defn- core-file? [file] (boolean (re-find #"/feature/[^/]+/core\.cljs$" file)))
(defn- routes-file? [file] (boolean (re-find #"/feature/[^/]+/routes\.cljs$" file)))

(defn- named [form] (when (symbol? form) (name form)))
(defn- head [form] (when (seq? form) (named (first form))))

(defn- subforms [form]
  (tree-seq coll? seq form))

(defn- calls [names form]
  (filter #(contains? names (head %)) (subforms form)))

(defn- mentions [names form]
  (filter #(contains? names (named %)) (subforms form)))

(defn- abridged [call]
  (list (first call) '…))

(defn- report [rule offenders]
  (str rule ":\n  " (str/join "\n  " (map pr-str offenders))))

(def ^:private atom-makers #{"atom" "ratom"})

(defn- module-atom? [top]
  (and (= "defonce" (head top))
       (contains? atom-makers (head (last top)))))

(defn- component-atoms [tree]
  (for [[file forms] tree
        :when (not (component-file? file))
        top forms
        :when (not (module-atom? top))
        call (calls atom-makers top)]
    [file call]))

(deftest a-view-owns-no-atom
  (let [offenders (component-atoms (source/tree))]
    (is (empty? offenders)
        (report "what a screen remembers is its `screen/register!` block" offenders))))

(defn- classes [tree]
  (for [[file forms] tree
        :when (feature-file? file)
        call (calls #{"create-class"} forms)]
    [file (abridged call)]))

(deftest a-view-is-a-function
  (let [offenders (classes (source/tree))]
    (is (empty? offenders)
        (report "a mount with a cleanup is `r/with-let` and its `finally`" offenders))))

(defn- opened-streams [with-let]
  (for [[bound value] (partition 2 (second with-let))
        :when (contains? #{"execute" "subscribe"} (head value))
        :when (= "http-api" (namespace (first value)))]
    bound))

(defn- closed-streams [with-let]
  (set (map second (calls #{"unsubscribe!"} (filter #(= "finally" (head %)) with-let)))))

(defn- unclosed-streams [tree]
  (for [[file forms] tree
        :let [with-lets (calls #{"with-let"} forms)
              opened (mapcat opened-streams with-lets)
              executed (filter #(= "http-api" (namespace (first %)))
                               (calls #{"execute" "subscribe"} forms))]
        offender (concat (for [with-let with-lets
                               stream (opened-streams with-let)
                               :when (not (contains? (closed-streams with-let) stream))]
                           stream)
                         (when (> (count executed) (count opened))
                           ['opened-outside-with-let]))]
    [file offender]))

(deftest every-stream-a-view-opens-is-closed-when-it-unmounts
  (let [offenders (unclosed-streams (source/tree))]
    (is (empty? offenders)
        (report "open it in a `with-let` binding and `unsubscribe!` it in the `finally`" offenders))))

(def ^:private command-home "src/shop/web/common/command.cljs")

(def ^:private not-a-form-exempt
  {"src/shop/web/feature/authentication/event.cljs"
   "the session check at boot and the stale-token reload: nobody clicks either"})

(defn- raw-executes-away-from-home [tree]
  (for [[file forms] tree
        :when (not= command-home file)
        mention (mentions #{"raw-execute"} forms)]
    [file mention]))

(deftest raw-execute-has-one-home
  (let [offenders (raw-executes-away-from-home (source/tree))]
    (is (empty? offenders)
        (report "a read is `http-api/execute`, a command is `common.command`'s" offenders))))

(defn- command-call? [form]
  (and (contains? #{"request" "request-ch" "submit"} (head form))
       (= "command" (namespace (first form)))))

(defn- commands-outside-a-submission [form]
  (cond
    (= "create-form-submission" (head form)) nil
    (command-call? form) [form]
    (coll? form) (mapcat commands-outside-a-submission form)))

(defn- stray-commands [tree]
  (for [[file forms] tree
        :when (not= command-home file)
        call (commands-outside-a-submission forms)]
    [file (abridged call)]))

(deftest a-command-is-a-form-submission
  (let [offenders (remove (comp not-a-form-exempt first) (stray-commands (source/tree)))]
    (is (empty? offenders)
        (report "make the button the submit of a form, one without fields if need be" offenders))))

(defn- event-io [tree]
  (for [[file forms] tree
        :when (event-file? file)
        call (calls #{"go" "go-loop" "fetch" "XMLHttpRequest." "raw-execute" "execute" "subscribe"
                      "request" "request-ch" "submit"}
                    forms)
        :when (not= "rf" (namespace (first call)))]
    [file (abridged call)]))

(deftest an-event-namespace-fires-nothing
  (let [offenders (remove (comp not-a-form-exempt first) (event-io (source/tree)))]
    (is (empty? offenders)
        (report "an event is `db → db`; the view opens the stream and submits the form" offenders))))

(deftest every-not-a-form-exemption-is-still-needed
  (let [tree (source/tree)
        firing (set (map first (concat (stray-commands tree) (event-io tree))))]
    (doseq [[file reason] not-a-form-exempt]
      (is (contains? firing file)
          (str file " is exempt for " reason ", and fires nothing any more")))))

(defn- events-nobody-loads [tree]
  (let [files (set (map first tree))]
    (for [[file forms] tree
          :when (core-file? file)
          :let [event-file (str/replace file #"core\.cljs$" "event.cljs")
                event-ns (source/file->ns event-file)]
          :when (contains? files event-file)
          :when (not (contains? (source/required forms) event-ns))]
      [file event-ns])))

(deftest every-feature-s-core-loads-its-events
  (let [offenders (events-nobody-loads (source/tree))]
    (is (empty? offenders)
        (report "unless `core.cljs` requires it, its events and subscriptions never exist" offenders))))

(defn- renders-outside-strict-mode [tree]
  (for [[file forms] tree
        call (calls #{"render"} forms)
        :let [element (last call)]
        :when (not (and (vector? element)
                        (= :> (first element))
                        (= "StrictMode" (named (second element)))))]
    [file call]))

(deftest the-root-renders-in-strict-mode
  (let [tree (source/tree)]
    (is (= 1 (count (calls #{"render"} (get (into {} tree) "src/shop/web/core.cljs")))))
    (is (empty? (renders-outside-strict-mode tree))
        (report "`[:> react/StrictMode …]`, in every build" (renders-outside-strict-mode tree)))))

(defn- page-count [forms]
  (count (filter #(and (contains? #{"def" "defn"} (head %)) (= "page" (named (second %)))) forms)))

(defn- page-count-offenders [tree]
  (for [[file forms] tree
        :let [pages (page-count forms)]
        :when (or (and (page-file? file) (not= 1 pages))
                  (and (fragments-file? file) (pos? pages)))]
    [file pages]))

(deftest one-page-per-view-file
  (let [offenders (page-count-offenders (source/tree))]
    (is (empty? offenders)
        (report "a `view_*.cljs` has one `page`, a `view.cljs` has none" offenders))))

(defn- routed-pages [forms]
  (let [aliases (source/aliases forms)]
    (for [[route component] (source/route-leaves (source/route-table forms))]
      [route (for [page (mentions #{"page"} [component])
                   :when (namespace page)]
               (source/ns->file (get aliases (symbol (namespace page)))))])))

(defn- routing-offenders [tree]
  (let [routed (mapcat (comp routed-pages second) (filter (comp routes-file? first) tree))
        times-routed (frequencies (mapcat second routed))]
    (concat (for [[route pages] routed :when (not= 1 (count pages))]
              [route :pages (count pages)])
            (for [[file _] tree
                  :when (page-file? file)
                  :let [times (get times-routed file 0)]
                  :when (not= 1 times)]
              [file :routed times])
            (for [file (keys times-routed) :when (not (page-file? file))]
              [file :not-a-page]))))

(deftest one-route-per-page
  (let [offenders (routing-offenders (source/tree))]
    (is (empty? offenders)
        (report "every route names one page, every page has one route" offenders))))

(def ^:private toolkit-api
  '#{bangmod.form.core bangmod.form.api bangmod.http-api.core bangmod.router.core
     bangmod.router.views})

(defn- toolkit-reach-ins [tree]
  (for [[file forms] tree
        lib (source/required forms)
        :when (str/starts-with? (str lib) "bangmod.")
        :when (not (toolkit-api lib))]
    [file lib]))

(deftest only-the-toolkit-s-public-namespaces-are-required
  (let [offenders (toolkit-reach-ins (source/tree))]
    (is (empty? offenders) (report "the rest of `bangmod.*` is the library's own" offenders))))

(defn- prints [tree]
  (for [[file forms] tree
        call (calls #{"println" "prn" "print" "pr"} forms)]
    [file call]))

(deftest nothing-is-printed
  (is (empty? (prints (source/tree))) (report "left behind" (prints (source/tree)))))

(deftest the-atom-guard-catches-an-offender
  (is (= '[["src/shop/web/feature/x/view_a.cljs" (r/atom false)]]
         (component-atoms
          (source/parse
           {"src/shop/web/feature/x/view_a.cljs" "(defn panel [] (let [open? (r/atom false)] [:p @open?]))"
            "src/shop/web/feature/x/event.cljs" "(defonce ^:private token (atom nil))"
            "src/shop/web/component/toggle.cljs" "(defn toggle [] (let [on? (r/atom false)] [:p @on?]))"})))))

(deftest the-function-guard-catches-an-offender
  (is (= ["src/shop/web/feature/x/view_a.cljs"]
         (map first (classes
                     (source/parse
                      {"src/shop/web/feature/x/view_a.cljs" "(defn panel [] (r/create-class {}))"
                       "src/shop/web/component/widget.cljs" "(defn widget [] (r/create-class {}))"}))))))

(deftest the-stream-guard-catches-an-offender
  (let [offenders #(map second (unclosed-streams (source/parse {"src/shop/web/feature/x/view_a.cljs" %})))]
    (is (= [] (offenders "(r/with-let [a (http-api/execute :x :y)] [:p] (finally (http-api/unsubscribe! a)))")))
    (is (= '[b] (offenders "(r/with-let [a (http-api/execute :x :y) b (http-api/execute :x :z)] [:p]
                              (finally (http-api/unsubscribe! a)))")))
    (is (= '[opened-outside-with-let] (offenders "(defn panel [] (let [a (http-api/execute :x :y)] [:p]))")))))

(deftest the-command-guards-catch-an-offender
  (let [tree (source/parse
              {"src/shop/web/feature/x/view_a.cljs"
               "(defn bad! [] (command/submit :x :delete))
                (def good! (form/create-form-submission f [_ _ dispatch] (dispatch (command/submit :x :delete))))"
               "src/shop/web/feature/x/event.cljs"
               "(rf/reg-sub :x/y (fn [db _] db))
                (defn watch [] @(rf/subscribe [:x/y]))
                (defn load! [] (a/go (a/<! (http-api/raw-execute :x :list))))"
               command-home "(defn request-ch [a e] (http-api/raw-execute a e))"})]
    (is (= '[["src/shop/web/feature/x/view_a.cljs" (command/submit …)]] (stray-commands tree)))
    (is (= '[["src/shop/web/feature/x/event.cljs" http-api/raw-execute]]
           (raw-executes-away-from-home tree)))
    (is (= '[(a/go …) (http-api/raw-execute …)] (map second (event-io tree))))))

(deftest the-event-loading-guard-catches-an-offender
  (is (= '[["src/shop/web/feature/x/core.cljs" shop.web.feature.x.event]]
         (events-nobody-loads
          (source/parse
           {"src/shop/web/feature/x/core.cljs" "(ns shop.web.feature.x.core (:require [shop.web.feature.x.routes :as routes]))"
            "src/shop/web/feature/x/event.cljs" "(ns shop.web.feature.x.event)"
            "src/shop/web/feature/y/core.cljs" "(ns shop.web.feature.y.core (:require [shop.web.feature.y.event]))"
            "src/shop/web/feature/y/event.cljs" "(ns shop.web.feature.y.event)"
            "src/shop/web/feature/z/core.cljs" "(ns shop.web.feature.z.core)"})))))

(deftest the-strict-mode-guard-catches-an-offender
  (let [offenders #(count (renders-outside-strict-mode (source/parse {"src/shop/web/core.cljs" %})))]
    (is (= 1 (offenders "(rdc/render @root [view/shop-app])")))
    (is (= 1 (offenders "(rdc/render @root (if debug? [:> react/StrictMode [view/shop-app]] [view/shop-app]))")))
    (is (= 0 (offenders "(rdc/render @root [:> react/StrictMode [view/shop-app]])")))))

(deftest the-page-guards-catch-every-way-of-getting-it-wrong
  (let [feature "src/shop/web/feature/x/"
        tree (source/parse
              {(str feature "view_a.cljs") "(def page 1)"
               (str feature "view_b.cljs") "(def page 1) (defn page [] 2)"
               (str feature "view_c.cljs") "(defn panel [] 1)"
               (str feature "view.cljs") "(defn page [] 1)"
               (str feature "routes.cljs")
               "(ns shop.web.feature.x.routes (:require [shop.web.feature.x.view-a :as a] [shop.web.feature.x.view-b :as b]
                                                         [shop.web.feature.x.view :as view]))
                (def routes [\"\" {\"/a\" [:a (wrap a/page)] \"/again\" [:again a/page] [\"/b/\" :id] [:b b/page]
                                   \"/fragment\" [:fragment view/page] \"/none\" [:none (fn [] [:p])]}])"})]
    (is (= {"view_b.cljs" 2 "view_c.cljs" 0 "view.cljs" 1}
           (into {} (map (fn [[file pages]] [(subs file (count feature)) pages]))
                 (page-count-offenders tree))))
    (is (= #{[:none :pages 0]
             [(str feature "view_a.cljs") :routed 2]
             [(str feature "view_c.cljs") :routed 0]
             [(str feature "view.cljs") :not-a-page]}
           (set (routing-offenders tree))))))

(deftest the-remaining-guards-catch-an-offender
  (let [tree (source/parse
              {"src/shop/web/x.cljs"
               "(ns shop.web.x (:require [bangmod.router.core :as router] [bangmod.router.internal :as internal]))
                (defn f [] (println \"here\"))"})]
    (is (= '[["src/shop/web/x.cljs" bangmod.router.internal]] (toolkit-reach-ins tree)))
    (is (= '[["src/shop/web/x.cljs" (println "here")]] (prints tree)))))
