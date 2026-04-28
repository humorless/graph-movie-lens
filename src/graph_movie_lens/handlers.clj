(ns graph-movie-lens.handlers
  (:require [reitit-extras.core :as reitit-extras]
            [ring.util.response :as response]
            [graph-movie-lens.views :as views]))

(defn default-handler
  [error-text status-code]
  (fn [_]
    (-> (views/error-page error-text)
        (reitit-extras/render-html)
        (response/status status-code))))

(defn home-handler
  [_]
  (reitit-extras/render-html views/home-page))
