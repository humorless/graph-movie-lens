# Architecture Notes

## 1. LadybugDB 的使用方式

### Embedded 還是 Server？

LadybugDB 以 **embedded** 模式運行——沒有獨立的 server process。
LadybugDB 的 JVM library 直接在 Clojure 程序的同一個 JVM 裡開啟資料庫檔案：

```clojure
;; src/graph_movie_lens/graph.clj
(Database. "db/graph-movie-lens.lbug")
```

這和 SQLite 的運作方式相同：資料庫就是一個檔案，程序開啟它、直接讀寫、程序結束時檔案留在磁碟上。

### 資料存放在哪裡？

資料存放在專案根目錄的 `db/` 目錄下（已被 `.gitignore` 排除，不進版本控制）：

```
db/
├── graph-movie-lens.lbug      # 主資料庫（LadybugDB 二進位格式）
├── graph-movie-lens.lbug.wal  # Write-Ahead Log（崩潰後資料一致性保證）
└── graph-movie-lens.sqlite    # 使用者帳號（SQLite，auth only）
```

資料在第一次啟動時由 `seed.clj` 從 `resources/movie-data/` 載入，之後重啟不需要重新 seed——資料已持久化在 `.lbug` 檔案裡。

### Graph 資料建模

使用 **Property Graph** 模型，共三種 schema：

```
NODE Movie
  movie_id : STRING  [PRIMARY KEY]   -- "1" 到 "1682"
  title    : STRING                  -- "Toy Story (1995)"

NODE User
  user_id  : STRING  [PRIMARY KEY]   -- "ml_1"..."ml_943" (MovieLens)
                                     -- "app_1", "app_2"... (本站帳號)

RELATIONSHIP RATED  (User --> Movie)
  rating   : INT64                   -- 1 到 5
```

User ID 的命名空間：

| 前綴 | 來源 | 範例 |
|------|------|------|
| `ml_` | MovieLens 100K 原始資料（943 位用戶） | `ml_42` |
| `app_` | 本站新註冊帳號（SQLite `users.id`） | `app_1` |

規模：Movie 1,682 個節點、User 943+ 個節點、RATED 80,000+ 條邊。

---

## 2. Graph Recommendation 的可解釋性

### 為什麼 Graph 推薦有可解釋性？

Graph CF 的推薦過程完全透明：

```
你 --[RATED 5]--> 《Toy Story》 <--[RATED 5]-- 鄰居 ml_42
                                               |
                                    [RATED 4]--> 《Fargo》（推薦給你）
```

每一個推薦結果都可以追溯到：**哪個鄰居推薦的、他給那部電影幾分、我們共同看過哪些電影**。這是矩陣分解（SVD/ALS）做不到的。

### 在哪裡下查詢？

透過 **REPL**。先啟動系統：

```
bb clj-repl
(reset)
```

然後在 REPL 裡引入需要的 namespace：

```clojure
(require '[integrant.repl.state :as state]
         '[graph-movie-lens.db :as db]
         '[graph-movie-lens.graph :as g])
```

### 取得自己的 user_id

帳號存在 SQLite，graph 裡的 `user_id` = `"app_" + SQLite id`：

```clojure
;; 查看所有已註冊帳號
(db/exec! (:graph-movie-lens.db/db state/system)
          {:select [:id :email] :from [:users]})
;; => [{:id 1, :email "you@example.com"}]
;; 你的 graph user_id = "app_1"
```

---

### 可解釋性查詢範例

以下查詢都可直接貼進 REPL 執行。把 `"app_1"` 換成你的實際 user_id。

```clojure
(def graph-db (:graph-movie-lens.graph/graph-db state/system))
```

#### ① 我評過哪些電影？

```clojure
(g/with-conn graph-db #(g/run-query %
  "MATCH (u:User {user_id: 'app_1'})-[r:RATED]->(m:Movie)
   RETURN m.title AS title, r.rating AS rating
   ORDER BY r.rating DESC"))
```

#### ② 誰是我的「鄰居」？（和我共同評分最多電影的用戶）

```clojure
(g/with-conn graph-db #(g/run-query %
  "MATCH (me:User {user_id: 'app_1'})-[:RATED]->(m:Movie)<-[:RATED]-(neighbor:User)
   WHERE neighbor.user_id <> 'app_1'
   WITH neighbor, count(m) AS overlap
   ORDER BY overlap DESC, neighbor.user_id ASC LIMIT 10
   RETURN neighbor.user_id AS neighbor, overlap AS common_movies"))
```

#### ③ 為什麼推薦某部電影？（追蹤推薦來源）

```clojure
;; 把 'Fargo' 換成你想查的電影名稱（部分比對）
(g/with-conn graph-db #(g/run-query %
  "MATCH (me:User {user_id: 'app_1'})-[:RATED]->(m:Movie)<-[:RATED]-(neighbor:User)
   WHERE neighbor.user_id <> 'app_1'
   WITH neighbor, count(m) AS overlap ORDER BY overlap DESC, neighbor.user_id ASC LIMIT 50
   WITH neighbor
   MATCH (neighbor)-[r:RATED]->(rec:Movie)
   WHERE rec.title CONTAINS 'Fargo'
   RETURN neighbor.user_id AS recommended_by,
          r.rating         AS their_rating
   ORDER BY their_rating DESC"))
```

#### ④ 我和某個鄰居共同看過哪些電影？

```clojure
;; 把 'ml_42' 換成 ② 查到的鄰居 user_id
(g/with-conn graph-db #(g/run-query %
  "MATCH (me:User {user_id: 'app_1'})-[r1:RATED]->(m:Movie)
         <-[r2:RATED]-(neighbor:User {user_id: 'ml_42'})
   RETURN m.title       AS movie,
          r1.rating     AS my_rating,
          r2.rating     AS their_rating
   ORDER BY my_rating DESC"))
```

#### ⑤ 某部電影的整體口碑（全體用戶評分分布）

```clojure
(g/with-conn graph-db #(g/run-query %
  "MATCH (u:User)-[r:RATED]->(m:Movie)
   WHERE m.title CONTAINS 'Schindler'
   RETURN m.title                AS title,
          count(r)               AS total_ratings,
          avg(r.rating)          AS avg_rating,
          min(r.rating)          AS min_rating,
          max(r.rating)          AS max_rating"))
```
