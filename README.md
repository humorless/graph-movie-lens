# graph-movie-lens

A collaborative filtering (CF) movie recommendation web app built on the [MovieLens 100K](http://grouplens.org/datasets/movielens/) dataset, with a graph-based recommendation engine powered by [LadybugDB](https://github.com/LadybugDB/ladybug).

## Features

- **Guest view** — top-rated movies ranked by average rating across all 80,000 existing ratings
- **Sign up / Sign in** — email + password accounts
- **Personalised recommendations** — user-based CF via Cypher graph queries; finds neighbours who share your taste and surfaces highly-rated movies you haven't seen yet
- **1–5 star ratings** — rate any recommended movie; it disappears from your list immediately
- **Live refresh** — the recommendation list polls for updates every 5 seconds without reloading the page (HTMX)
- **Periodic recomputation** — a background scheduler recomputes recommendations every 5 seconds as new ratings arrive

## How it works

The recommendation engine stores movies, users, and ratings as a property graph in an embedded LadybugDB instance. On each recomputation cycle, a Cypher query finds your nearest neighbours (users who rated the same movies), then surfaces movies they rated highly that you haven't seen. New users fall back to the global top-rated list until they've rated enough movies to have neighbours.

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

## Dataset

MovieLens 100K — 100,000 ratings from 943 users on 1,682 movies, collected 1997–1998. Provided by [GroupLens Research](http://grouplens.org). Non-commercial use only; please cite:

> F. Maxwell Harper and Joseph A. Konstan. 2015. The MovieLens Datasets: History and Context. ACM TiiS 5(4).

## Deployment

See the [Kamal deployment docs](https://stack.bogoyavlensky.com/docs/lite/kamal).

Set the `SESSION_SECRET_KEY` environment variable (any random 16+ character string) before deploying.

---

_Scaffolded with [clojure-stack-lite](https://github.com/abogoyavlensky/clojure-stack-lite)._
