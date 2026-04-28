(ns graph-movie-lens.routes
  (:require [ring.util.response :as response]
            [graph-movie-lens.handlers :as handlers]))

(def routes
  [["/" {:name ::home
         :get {:handler handlers/home-handler}
         :responses {200 {:body string?}}}]
   ["/health" {:name ::health-check
               :get {:handler (fn [_] (response/response "OK"))}}]])
