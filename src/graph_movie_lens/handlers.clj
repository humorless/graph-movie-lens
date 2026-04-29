(ns graph-movie-lens.handlers
  "Ring HTTP handlers for all routes."
  (:require [clojure.string :as str]
            [reitit-extras.core :as reitit-extras]
            [ring.util.response :as response]
            [graph-movie-lens.auth :as auth]
            [graph-movie-lens.graph :as graph]
            [graph-movie-lens.recommend :as recommend]
            [graph-movie-lens.views :as views]))

(defn default-handler [error-text status-code]
  (fn [_]
    (-> (views/error-page error-text)
        (reitit-extras/render-html)
        (response/status status-code))))

;; Home

(defn home-handler [request]
  (let [{:keys [graph-db]} (:context request)
        user     (auth/current-user request)
        all-recs (if user
                   (recommend/get-user-recs graph-db (auth/app-user-id user))
                   (recommend/get-guest-recs))
        {:keys [recs has-more next-offset]} (recommend/page-recs all-recs "" 0)]
    (reitit-extras/render-html (views/home-page user all-recs recs has-more next-offset))))

;; Auth — sign-up

(defn signup-handler [request]
  (if (auth/current-user request)
    (response/redirect "/")
    (reitit-extras/render-html (views/signup-page []))))

(defn- validate-signup [email password]
  (cond-> []
    (str/blank? email)           (conj "Email is required.")
    (not (str/includes? email "@")) (conj "Enter a valid email address.")
    (str/blank? password)        (conj "Password is required.")
    (< (count password) 8)       (conj "Password must be at least 8 characters.")))

(defn signup-submit-handler [request]
  (let [{:keys [db graph-db]} (:context request)
        {:keys [email password]} (:params request)
        errors (validate-signup email password)]
    (if (seq errors)
      (reitit-extras/render-html (views/signup-page errors))
      (try
        (let [user (auth/create-user! db email password)
              uid  (auth/app-user-id user)]
          (graph/with-conn graph-db
            (fn [conn]
              (.query conn (str "MERGE (:User {user_id: '" uid "'})"))))
          (-> (response/redirect "/")
              (auth/login! user)))
        (catch Exception e
          (let [msg (.getMessage e)
                errors (if (and msg (str/includes? msg "UNIQUE"))
                         ["An account with this email already exists."]
                         ["Sign-up failed. Please try again."])]
            (reitit-extras/render-html (views/signup-page errors))))))))

;; Auth — sign-in / sign-out

(defn login-handler [request]
  (if (auth/current-user request)
    (response/redirect "/")
    (reitit-extras/render-html (views/login-page []))))

(defn login-submit-handler [request]
  (let [{:keys [db]} (:context request)
        {:keys [email password]} (:params request)]
    (if-let [user (auth/authenticate db email password)]
      (-> (response/redirect "/")
          (auth/login! user))
      (reitit-extras/render-html (views/login-page ["Invalid email or password."])))))

(defn logout-handler [_]
  (-> (response/redirect "/")
      (auth/logout!)))

;; Ratings page

(defn ratings-handler [request]
  (let [user (auth/current-user request)]
    (if-not user
      (response/redirect "/login")
      (let [{:keys [graph-db]} (:context request)
            rated (recommend/get-user-rated-movies graph-db (auth/app-user-id user))]
        (reitit-extras/render-html (views/ratings-page user rated))))))

;; Recommendations (HTMX partial)

(defn recommendations-handler [request]
  (let [{:keys [graph-db]} (:context request)
        user   (auth/current-user request)
        genre  (get-in request [:params :genre] "")
        offset (try (Integer/parseInt (get-in request [:params :offset] "0"))
                    (catch Exception _ 0))
        {:keys [recs has-more next-offset]}
        (if user
          (recommend/get-recs-page graph-db (auth/app-user-id user) genre offset)
          (recommend/get-guest-recs-page genre offset))]
    (reitit-extras/render-html
      (views/recommendation-fragment recs user has-more genre next-offset))))

;; Rating

(defn rate-movie-handler [request]
  (let [user (auth/current-user request)]
    (if-not user
      (-> (response/response "Unauthorized")
          (response/status 401))
      (let [{:keys [graph-db]} (:context request)
            {:keys [movie-id rating]} (:params request)
            rating-int (try (Integer/parseInt rating) (catch Exception _ nil))]
        (if (or (nil? rating-int) (< rating-int 1) (> rating-int 5))
          (-> (response/response "Rating must be 1–5")
              (response/status 400))
          (let [uid (auth/app-user-id user)]
            (graph/with-conn graph-db
              (fn [conn]
                (.query conn
                  (str "MATCH (u:User {user_id: '" uid "'}), "
                       "(m:Movie {movie_id: '" movie-id "'}) "
                       "CREATE (u)-[:RATED {rating: " rating-int "}]->(m)"))))
            (recommend/invalidate-user! uid)
            (let [{:keys [recs has-more next-offset]}
                  (recommend/get-recs-page graph-db uid "" 0)]
              (reitit-extras/render-html
                (views/recommendation-fragment recs user has-more "" next-offset)))))))))
