(ns graph-movie-lens.recommend
  "CF recommendation engine: background recomputation and recommendations cache."
  (:require [clojure.tools.logging :as log]
            [integrant-extras.core :as ig-extras]
            [integrant.core :as ig]
            [graph-movie-lens.graph :as graph])
  (:import [java.util.concurrent Executors TimeUnit]))

(def ^:private recs-cache
  (atom {:guest []}))

(defn- guest-cypher []
  (str "MATCH (u:User)-[r:RATED]->(m:Movie) "
       "WITH m, avg(r.rating) AS avg_rating, count(r) AS cnt "
       "WHERE cnt >= 10 "
       "RETURN m.movie_id AS movie_id, m.title AS title, avg_rating "
       "ORDER BY avg_rating DESC, m.movie_id ASC LIMIT 20"))

(defn- cf-cypher [uid]
  (str "MATCH (target:User {user_id: '" uid "'})-[:RATED]->(m:Movie)"
       "<-[:RATED]-(neighbor:User) "
       "WHERE neighbor.user_id <> '" uid "' "
       "WITH neighbor, count(m) AS overlap "
       "ORDER BY overlap DESC LIMIT 50 "
       "WITH neighbor "
       "MATCH (neighbor)-[r:RATED]->(rec:Movie) "
       "WHERE NOT EXISTS { MATCH (t2:User {user_id: '" uid "'})-[:RATED]->(rec) } "
       "RETURN rec.movie_id AS movie_id, rec.title AS title, "
       "       avg(r.rating) AS avg_rating "
       "ORDER BY avg_rating DESC, movie_id ASC LIMIT 20"))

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
