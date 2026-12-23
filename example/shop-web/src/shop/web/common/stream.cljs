(ns shop.web.common.stream
  "Why an `:sse` stream was refused or cut off, read off its handle. What it last delivered is
   `(:data @handle)`, nil until its first frame.")

(defn last-error
  "Why the stream behind `handle` was last refused or cut off; nil while it is open."
  [handle]
  (:error @handle))

(defn not-found?
  "Has the server answered that what this stream is about does not exist?"
  [handle]
  (= "HTTP 404" (last-error handle)))
