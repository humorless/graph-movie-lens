(require '[integrant.repl.state :as state]
         '[graph-movie-lens.db :as db]
         '[graph-movie-lens.graph :as g])

;; 查看所有已註冊帳號
(db/exec! (:graph-movie-lens.db/db state/system)
          {:select [:id :email]
           :from [:users]})
;; => [{:id 1, :email "you@example.com"}]
;; 你的 graph user_id = "app_1"

(def graph-db (:graph-movie-lens.graph/graph-db state/system))

;; Which movies did I score?
(g/with-conn graph-db #(g/run-query %
                                    "MATCH (u:User {user_id: 'app_1'})-[r:RATED]->(m:Movie)
   RETURN m.title AS title, r.rating AS rating
   ORDER BY r.rating DESC"))

;; Who are my neighbors?
(g/with-conn graph-db #(g/run-query %
                                    "MATCH (me:User {user_id: 'app_1'})-[:RATED]->(m:Movie)<-[:RATED]-(neighbor:User)
   WHERE neighbor.user_id <> 'app_1'
   WITH neighbor, count(m) AS overlap
   ORDER BY overlap DESC, neighbor.user_id ASC LIMIT 10
   RETURN neighbor.user_id AS neighbor, overlap AS common_movies"))

;; Why did you recommend the movie named 'Balto'?
(g/with-conn graph-db #(g/run-query %
                                    "MATCH (me:User {user_id: 'app_1'})-[:RATED]->(m:Movie)<-[:RATED]-(neighbor:User)
   WHERE neighbor.user_id <> 'app_1'
   WITH neighbor, count(m) AS overlap ORDER BY overlap DESC, neighbor.user_id ASC LIMIT 50
   WITH neighbor
   MATCH (neighbor)-[r:RATED]->(rec:Movie)
   WHERE rec.title CONTAINS 'Balto'
   RETURN neighbor.user_id AS recommended_by,
          r.rating         AS their_rating
   ORDER BY their_rating DESC"))
