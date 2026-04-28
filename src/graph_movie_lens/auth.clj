(ns graph-movie-lens.auth
  "User authentication: password hashing, sign-up/sign-in, session helpers."
  (:require [buddy.hashers :as hashers]
            [graph-movie-lens.db :as db]))

(defn hash-password [raw]
  (hashers/derive raw {:alg :bcrypt+sha512}))

(defn check-password [raw stored-hash]
  (:valid (hashers/verify raw stored-hash)))

(defn create-user!
  "Insert a new user row. Returns the created row or throws on duplicate email."
  [db email raw-password]
  (db/exec-one! db {:insert-into :users
                    :values [{:email email
                              :password_hash (hash-password raw-password)}]
                    :returning [:id :email]}))

(defn find-user-by-email
  "Return the user map for email, or nil."
  [db email]
  (db/exec-one! db {:select [:*]
                    :from [:users]
                    :where [:= :email email]}))

(defn authenticate
  "Verify (email, password) and return the user map on success, nil on failure."
  [db email password]
  (when-let [user (find-user-by-email db email)]
    (when (check-password password (:password-hash user))
      user)))

(defn app-user-id
  "Return the graph DB user_id string for a SQLite user map."
  [user]
  (str "app_" (:id user)))

(defn current-user
  "Return the session user map, or nil for guests."
  [request]
  (get-in request [:session :user]))

(defn login!
  "Return a response map with session populated for the given user."
  [response user]
  (assoc response :session {:user (select-keys user [:id :email])}))

(defn logout!
  "Return a response map with session cleared."
  [response]
  (assoc response :session nil))
