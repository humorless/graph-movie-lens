(ns graph-movie-lens.recommend
  "CF recommendation engine: background recomputation and recommendations cache."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [integrant-extras.core :as ig-extras]
            [integrant.core :as ig]
            [graph-movie-lens.graph :as graph])
  (:import [java.util.concurrent Executors TimeUnit]))

(def ^:private page-size 20)

(def ^:private recs-cache
  (atom {:guest []}))

(defn- guest-cypher []
  (str "MATCH (u:User)-[r:RATED]->(m:Movie) "
       "WITH m, avg(r.rating) AS avg_rating, count(r) AS cnt "
       "WHERE cnt >= 10 "
       "RETURN m.movie_id AS movie_id, m.title AS title, m.genres AS genres, avg_rating "
       "ORDER BY avg_rating DESC, m.movie_id ASC LIMIT 60"))

(defn- cf-cypher [uid]
  (str "MATCH (target:User {user_id: '" uid "'})-[:RATED]->(m:Movie)"
       "<-[:RATED]-(neighbor:User) "
       "WHERE neighbor.user_id <> '" uid "' "
       "WITH neighbor, count(m) AS overlap "
       "ORDER BY overlap DESC, neighbor.user_id ASC LIMIT 50 "
       "WITH neighbor "
       "MATCH (neighbor)-[r:RATED]->(rec:Movie) "
       "WHERE NOT EXISTS { MATCH (t2:User {user_id: '" uid "'})-[:RATED]->(rec) } "
       "RETURN rec.movie_id AS movie_id, rec.title AS title, rec.genres AS genres, "
       "       avg(r.rating) AS avg_rating "
       "ORDER BY avg_rating DESC, movie_id ASC LIMIT 60"))

(defn- rated-cypher [uid]
  (str "MATCH (u:User {user_id: '" uid "'})-[r:RATED]->(m:Movie) "
       "RETURN m.movie_id AS movie_id, m.title AS title, r.rating AS rating "
       "ORDER BY r.rating DESC"))

(defn- app-user-ids [graph-db]
  (graph/with-conn graph-db
    (fn [conn]
      (->> (graph/run-query conn
             "MATCH (u:User) WHERE u.user_id STARTS WITH 'app_' RETURN u.user_id AS user_id")
           (map :user-id)))))

(defn recompute-all!
  "Recompute recommendations for all app users and guest, update the cache atom."
  [graph-db]
  (try
    (let [guest-recs (graph/with-conn graph-db
                       (fn [conn] (graph/run-query conn (guest-cypher))))
          user-ids   (app-user-ids graph-db)
          user-recs  (into {}
                           (for [uid user-ids]
                             [uid (graph/with-conn graph-db
                                    (fn [conn]
                                      (let [cf (graph/run-query conn (cf-cypher uid))]
                                        (if (seq cf)
                                          cf
                                          (graph/run-query conn (guest-cypher))))))]))

          new-cache  (merge {:guest guest-recs} user-recs)]
      (reset! recs-cache new-cache))
    (catch Exception e
      (log/error e "[RECOMMEND] Error during recomputation"))))

(defn get-guest-recs
  "Return cached top-rated movie recommendations for unauthenticated users."
  []
  (:guest @recs-cache))

(defn get-user-recs
  "Return cached CF recommendations for user-id.
   Falls back to top-rated movies for users with no rating history (cold start)."
  [graph-db user-id]
  (or (get @recs-cache user-id)
      (let [recs (graph/with-conn graph-db
                   (fn [conn]
                     (let [cf (graph/run-query conn (cf-cypher user-id))]
                       (if (seq cf)
                         cf
                         (graph/run-query conn (guest-cypher))))))]
        (swap! recs-cache assoc user-id recs)
        recs)))

(defn get-user-rated-movies
  "Return movies the user has already rated, sorted by rating descending."
  [graph-db user-id]
  (graph/with-conn graph-db
    (fn [conn] (graph/run-query conn (rated-cypher user-id)))))

(defn- filter-by-genre [recs genre]
  (if (str/blank? genre)
    recs
    (filter #(str/includes? (str (:genres %)) genre) recs)))

(defn page-recs
  "Filter and paginate a recommendations list.
   Returns {:recs page-vec :has-more bool :next-offset int}."
  [all-recs genre offset]
  (let [filtered (vec (filter-by-genre all-recs genre))
        n        (count filtered)
        start    (min offset n)
        end      (min (+ start page-size) n)]
    {:recs        (subvec filtered start end)
     :has-more    (> n end)
     :next-offset end}))

(defn get-recs-page
  "Return a paginated, genre-filtered page of recommendations from the cache."
  [graph-db user-id genre offset]
  (page-recs (get-user-recs graph-db user-id) genre offset))

(defn get-guest-recs-page
  "Return a paginated, genre-filtered page of guest recommendations from the cache."
  [genre offset]
  (page-recs (get-guest-recs) genre offset))

(defn invalidate-user!
  "Remove a user's recommendation cache so the next call fetches fresh data."
  [user-id]
  (swap! recs-cache dissoc user-id))

(defmethod ig/assert-key ::engine
  [_ params]
  (ig-extras/validate-schema!
    {:component ::engine
     :data params
     :schema [:map
              [:graph-db any?]
              [:interval-ms pos-int?]]}))

(defmethod ig/init-key ::engine
  [_ {:keys [graph-db interval-ms]}]
  (log/info "[RECOMMEND] Starting recommendation engine, interval:" interval-ms "ms")
  (recompute-all! graph-db)
  (let [scheduler (Executors/newSingleThreadScheduledExecutor)]
    (.scheduleAtFixedRate scheduler
                          #(recompute-all! graph-db)
                          interval-ms
                          interval-ms
                          TimeUnit/MILLISECONDS)
    {:scheduler scheduler :graph-db graph-db}))

(defmethod ig/halt-key! ::engine
  [_ {:keys [scheduler]}]
  (log/info "[RECOMMEND] Stopping recommendation engine")
  (.shutdown scheduler)
  (.awaitTermination scheduler 5 TimeUnit/SECONDS))
