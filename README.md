# graph-movie-lens

A collaborative filtering (CF) movie recommendation web app built on the [MovieLens 100K](http://grouplens.org/datasets/movielens/) dataset, with a graph-based recommendation engine powered by [LadybugDB](https://github.com/LadybugDB/ladybug).

## Features

- **Guest view** — top-rated movies ranked by average rating across all 80,000 existing ratings
- **Sign up / Sign in** — email + password accounts
- **Personalised recommendations** — user-based CF via Cypher graph queries; finds neighbours who share your taste and surfaces highly-rated movies you haven't seen yet
- **1–5 scale ratings** — click "評分" on any card to expand the rating form; the movie disappears from your list immediately after rating
- **On-demand refresh** — click "重新推薦" to pull the latest recommendations without reloading the page
- **Periodic recomputation** — a background scheduler recomputes recommendations every 5 seconds as new ratings arrive

## Using the App

1. **Open** `http://localhost:8000` — you'll see the top-rated movies from the MovieLens dataset.
2. **Sign up** with any email and a password (min 8 characters).
3. After signing in, the page shows **"為你推薦"** — initially the global top-rated list (cold start). Each card has a subtle **「評分」** link on the right.
4. **Click 「評分」** on a card to expand the rating form. Pick a score from 1 (差) to 5 (極佳). The card disappears immediately.
5. Rate a handful of movies, then click **「⟳ 重新推薦」** — the system finds MovieLens users with similar taste and recommends movies they liked that you haven't seen.
6. Visit **「我的評分」** in the top nav to see the full history of everything you've rated.
7. **Sign out** via the button in the top-right nav.

## How it works

The recommendation engine stores movies, users, and ratings as a property graph in an embedded LadybugDB instance. A Cypher query finds your nearest neighbours (users who rated the same movies), then surfaces movies they rated highly that you haven't seen. New users fall back to the global top-rated list until they've rated enough movies to have neighbours.

```
User -[:RATED]-> Movie
```

SQLite handles user accounts (auth only). All rating and recommendation data lives in the graph.

## Development

Install Java, Clojure, Babashka, and TailwindCSS via [mise](https://mise.jdx.dev/):

```shell
mise trust && mise install
```

Start the REPL and boot the system:

```shell
bb clj-repl
```
```clojure
(reset)
```

The server starts at `http://localhost:8000`. On first boot it seeds the graph from `resources/movie-data/` (takes a few seconds). Subsequent restarts skip seeding.

TailwindCSS rebuilds automatically whenever you change source files.

Other useful commands:

```shell
bb test      # run tests
bb check     # lint + format + outdated + tests
bb fmt       # auto-fix formatting
```

## Documentation

| File | Description |
|------|-------------|
| [`resources/docs/project-desc.txt`](resources/docs/project-desc.txt) | Original project requirements — feature list and CF algorithm constraints |
| [`resources/docs/architecture-notes.md`](resources/docs/architecture-notes.md) | How LadybugDB is used (embedded mode, data file layout, graph schema); REPL Cypher queries for verifying and explaining recommendation results |

## Dataset

MovieLens 100K — 100,000 ratings from 943 users on 1,682 movies, collected 1997–1998. Provided by [GroupLens Research](http://grouplens.org). Non-commercial use only; please cite:

> F. Maxwell Harper and Joseph A. Konstan. 2015. The MovieLens Datasets: History and Context. ACM TiiS 5(4).

## Deployment

See the [Kamal deployment docs](https://stack.bogoyavlensky.com/docs/lite/kamal).

Set the `SESSION_SECRET_KEY` environment variable (any random 16+ character string) before deploying.

---

_Scaffolded with [clojure-stack-lite](https://github.com/abogoyavlensky/clojure-stack-lite)._
