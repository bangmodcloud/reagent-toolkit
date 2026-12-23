(ns shop.web.config
  "What the build decides. The environment variable of the same name replaces a default."
  (:require-macros [adzerk.env :as env]))

(declare API_BASE_URL)

(env/def API_BASE_URL "http://localhost:3014")
