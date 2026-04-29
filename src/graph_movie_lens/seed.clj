(ns graph-movie-lens.seed
  "One-time seeding of LadybugDB graph from MovieLens 100K dataset files."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log])
  (:import [java.io BufferedReader InputStreamReader]
           [com.ladybugdb Connection]))

(defn- read-latin1-resource
  "Read a classpath resource file using ISO-8859-1 encoding, return seq of lines."
  [path]
  (with-open [rdr (-> (io/resource path)
                      io/input-stream
                      (InputStreamReader. "ISO-8859-1")
                      BufferedReader.)]
    (doall (line-seq rdr))))

(defn- csv-field [s]
  (str "\"" (str/replace (str s) "\"" "\"\"") "\""))

(defn- write-temp-csv [filename header rows]
  (let [path (str (System/getProperty "java.io.tmpdir") "/" filename)]
    (spit path (str header "\n"))
    (doseq [row rows]
      (spit path (str row "\n") :append true))
    path))

(def ^:private genre-names
  ["unknown" "Action" "Adventure" "Animation" "Children's" "Comedy"
   "Crime" "Documentary" "Drama" "Fantasy" "Film-Noir" "Horror"
   "Musical" "Mystery" "Romance" "Sci-Fi" "Thriller" "War" "Western"])

(defn- parse-genre-flags [flags]
  (->> (map-indexed (fn [i f] (when (= f "1") (nth genre-names i nil))) flags)
       (remove nil?)
       (remove #(= % "unknown"))
       (str/join ",")))

(defn- parse-movies []
  (->> (read-latin1-resource "movie-data/u.item")
       (map #(str/split % #"\|"))
       (filter #(>= (count %) 24))
       (map (fn [[id title _ _ _ & genre-flags]]
              (str id "," (csv-field title) "," (csv-field (parse-genre-flags genre-flags)))))))

(defn- parse-ratings []
  (->> (read-latin1-resource "movie-data/ua.base")
       (map #(str/split % #"\t"))
       (filter #(= (count %) 4))
       (map (fn [[uid mid rating _]]
              {:user-id (str "ml_" uid)
               :movie-id mid
               :rating rating}))))

(defn- seed-graph! [conn]
  (let [ratings (parse-ratings)
        user-ids (distinct (map :user-id ratings))]
    (log/info "[SEED] Writing temp CSVs...")
    (let [movies-csv (write-temp-csv "lbug_movies.csv"
                                     "movie_id,title,genres"
                                     (parse-movies))
          users-csv  (write-temp-csv "lbug_users.csv"
                                     "user_id"
                                     user-ids)
          rated-csv  (write-temp-csv "lbug_rated.csv"
                                     "from,to,rating"
                                     (map #(str (:user-id %) ","
                                                (:movie-id %) ","
                                                (:rating %))
                                          ratings))]
      (log/info "[SEED] Loading movies...")
      (let [r (.query conn (str "COPY Movie FROM '" movies-csv "' (header=true)"))]
        (when-not (.isSuccess r)
          (throw (ex-info "Movie seed failed" {:error (.getErrorMessage r)}))))
      (log/info "[SEED] Loading users...")
      (let [r (.query conn (str "COPY User FROM '" users-csv "' (header=true)"))]
        (when-not (.isSuccess r)
          (throw (ex-info "User seed failed" {:error (.getErrorMessage r)}))))
      (log/info "[SEED] Loading ratings...")
      (let [r (.query conn (str "COPY RATED FROM '" rated-csv "' (header=true)"))]
        (when-not (.isSuccess r)
          (throw (ex-info "Rating seed failed" {:error (.getErrorMessage r)}))))
      (log/info "[SEED] Seed complete."))))

(defn- movie-count [conn]
  (let [result (.query conn "MATCH (m:Movie) RETURN count(m) AS cnt")]
    (when (.hasNext result)
      (let [v (.getValue (.getValue (.getNext result) 0))]
        (long v)))))

(defn maybe-seed!
  "Seed the graph DB from MovieLens data files if the graph is empty."
  [db]
  (let [conn (Connection. db)]
    (try
      (when (zero? (or (movie-count conn) 0))
        (log/info "[SEED] Graph is empty, seeding from MovieLens data...")
        (seed-graph! conn))
      (finally
        (.close conn)))))
