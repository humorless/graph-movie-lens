(ns graph-movie-lens.graph
  "LadybugDB embedded graph database component and query utilities."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [integrant-extras.core :as ig-extras]
            [integrant.core :as ig]
            [graph-movie-lens.seed :as seed])
  (:import [com.ladybugdb Database Connection]))

(def ^:private schema-ddl
  ["CREATE NODE TABLE IF NOT EXISTS Movie(movie_id STRING, title STRING, genres STRING, PRIMARY KEY(movie_id))"
   "CREATE NODE TABLE IF NOT EXISTS User(user_id STRING, PRIMARY KEY(user_id))"
   "CREATE REL TABLE IF NOT EXISTS RATED(FROM User TO Movie, rating INT64)"])

(defn run-query
  "Execute a Cypher query string and return a vector of keyword-keyed maps.
   FlatTuple values are extracted immediately before the next getNext call."
  [conn cypher]
  (let [result (.query conn cypher)]
    (when-not (.isSuccess result)
      (throw (ex-info "LadybugDB query failed"
                      {:cypher cypher :error (.getErrorMessage result)})))
    (let [n (.getNumColumns result)
          col-names (mapv #(-> (.getColumnName result %)
                               (str/replace "_" "-")
                               keyword)
                          (range n))]
      (loop [rows []]
        (if (.hasNext result)
          (let [tuple (.getNext result)
                row (into {} (map-indexed
                               (fn [i col]
                                 [col (.getValue (.getValue tuple (long i)))])
                               col-names))]
            (recur (conj rows row)))
          rows)))))

(defn run-query-one
  "Execute a Cypher query and return the first result map, or nil."
  [conn cypher]
  (first (run-query conn cypher)))

(defn with-conn
  "Open a Connection to db, call (f conn), close in finally.
   Usage: (with-conn db (fn [conn] (run-query conn \"MATCH ...\")))"
  [db f]
  (let [conn (Connection. db)]
    (try
      (f conn)
      (finally
        (.close conn)))))

(defn- init-schema! [conn]
  (doseq [ddl schema-ddl]
    (let [r (.query conn ddl)]
      (when-not (.isSuccess r)
        (throw (ex-info "Schema init failed"
                        {:ddl ddl :error (.getErrorMessage r)}))))))

(defmethod ig/assert-key ::graph-db
  [_ params]
  (ig-extras/validate-schema!
    {:component ::graph-db
     :data params
     :schema [:map [:db-path string?]]}))

(defmethod ig/init-key ::graph-db
  [_ {:keys [db-path]}]
  (log/info "[GRAPH] Starting LadybugDB at" db-path)
  (let [db (Database. db-path)]
    (with-conn db init-schema!)
    (seed/maybe-seed! db)
    db))

(defmethod ig/halt-key! ::graph-db
  [_ db]
  (log/info "[GRAPH] Closing LadybugDB")
  (try (.close db) (catch Exception _)))
