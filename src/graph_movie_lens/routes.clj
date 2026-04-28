(ns graph-movie-lens.routes
  "Reitit route definitions."
  (:require [ring.util.response :as response]
            [graph-movie-lens.handlers :as handlers]))

(def routes
  [["/" {:name ::home
         :get {:handler handlers/home-handler}
         :responses {200 {:body string?}}}]
   ["/health" {:name ::health-check
               :get {:handler (fn [_] (response/response "OK"))}}]
   ["/signup" {:name ::signup
               :get  {:handler handlers/signup-handler}
               :post {:handler handlers/signup-submit-handler}}]
   ["/login" {:name ::login
              :get  {:handler handlers/login-handler}
              :post {:handler handlers/login-submit-handler}}]
   ["/logout" {:name ::logout
               :post {:handler handlers/logout-handler}}]
   ["/ratings" {:name ::ratings
               :get {:handler handlers/ratings-handler}}]
   ["/recommendations" {:name ::recommendations
                        :get {:handler handlers/recommendations-handler}
                        :responses {200 {:body string?}}}]
   ["/rate" {:name ::rate
             :post {:handler handlers/rate-movie-handler}}]])
