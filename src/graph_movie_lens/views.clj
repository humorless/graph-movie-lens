(ns graph-movie-lens.views
  "Hiccup HTML views: layout, auth forms, recommendations, and rating UI."
  (:require [manifest-edn.core :as manifest]
            [ring.middleware.anti-forgery :refer [*anti-forgery-token*]]))

(defn- csrf-input []
  [:input {:type "hidden"
           :name "__anti-forgery-token"
           :value *anti-forgery-token*}])

(defn- nav-bar [user]
  [:nav {:class ["bg-slate-900" "text-white" "px-6" "py-3" "flex"
                 "items-center" "justify-between"]}
   [:a {:href "/" :class ["font-bold" "text-lg"]} "🎬 MovieLens CF"]
   [:div {:class ["flex" "gap-4" "items-center"]}
    (if user
      (list
        [:span {:class ["text-slate-300" "text-sm"]} (:email user)]
        [:form {:method "post" :action "/logout"}
         (csrf-input)
         [:button {:type "submit"
                   :class ["text-sm" "bg-slate-700" "hover:bg-slate-600"
                           "px-3" "py-1" "rounded"]}
          "Sign out"]])
      (list
        [:a {:href "/login"
             :class ["text-sm" "hover:text-slate-300"]} "Sign in"]
        [:a {:href "/signup"
             :class ["text-sm" "bg-emerald-600" "hover:bg-emerald-500"
                     "px-3" "py-1" "rounded"]}
         "Sign up"]))]])

(defn base
  "Base HTML page layout with nav bar."
  [user & content]
  [:html {:lang "en"}
   [:head
    [:meta {:charset "UTF-8"}]
    [:meta {:name "viewport"
            :content "width=device-width, initial-scale=1"}]
    [:link {:type "text/css"
            :href (manifest/asset "css/output.css")
            :rel "stylesheet"}]
    [:title "MovieLens CF Recommender"]]
   [:body {:class ["bg-slate-50" "text-slate-800" "min-h-screen"]}
    (nav-bar user)
    [:main {:class ["container" "mx-auto" "px-4" "py-8" "max-w-4xl"]}
     content]
    [:script {:type "text/javascript"
              :src (manifest/asset "js/htmx.min.js")
              :defer true}]]])

(defn- star-rating-form [movie-id]
  [:form {:hx-post "/rate"
          :hx-swap "outerHTML"
          :hx-target (str "#movie-" movie-id)
          :class ["flex" "gap-1" "mt-2"]}
   (csrf-input)
   [:input {:type "hidden" :name "movie-id" :value movie-id}]
   (for [star (range 1 6)]
     [:button {:type "submit"
               :name "rating"
               :value (str star)
               :class ["text-xl" "hover:scale-110" "transition-transform"
                       "cursor-pointer"]}
      "★"])])

(defn- movie-card [movie user]
  [:div {:id (str "movie-" (:movie-id movie))
         :class ["bg-white" "border" "border-slate-200" "rounded-lg"
                 "p-4" "shadow-sm"]}
   [:h3 {:class ["font-semibold" "text-slate-900"]} (:title movie)]
   (when user
     (star-rating-form (:movie-id movie)))
   (when-not user
     [:p {:class ["text-sm" "text-slate-500" "mt-1"]}
      (str "Avg rating: " (format "%.2f" (double (:avg-rating movie))))])])

(defn recommendation-list
  "HTML fragment for the recommendation list — used as HTMX partial."
  [recs user]
  (if (seq recs)
    [:div {:class ["grid" "gap-3"]}
     (for [m recs]
       (movie-card m user))]
    [:p {:class ["text-slate-500" "italic"]}
     (if user
       "No recommendations yet — rate a few movies to get started!"
       "No top-rated movies found.")]))

(defn recommendations-div
  "Recommendations section with HTMX 5-second auto-refresh."
  [recs user]
  [:div#recommendations
   {:hx-get "/recommendations"
    :hx-trigger "every 5s"
    :hx-swap "innerHTML"
    :hx-target "#recommendations"}
   (recommendation-list recs user)])

(defn- rated-movie-row [{:keys [title rating]}]
  [:li {:class ["flex" "justify-between" "py-2" "border-b" "border-slate-100"]}
   [:span title]
   [:span {:class ["text-yellow-500"]}
    (apply str (repeat rating "★"))]])

(defn home-page
  "Full home page. Shows top-rated for guests; rated + CF recs for logged-in users."
  [user recs rated-movies]
  (base user
    (if user
      (list
        [:h2 {:class ["text-2xl" "font-bold" "mb-4"]} "Recommended for You"]
        (recommendations-div recs user)
        (when (seq rated-movies)
          (list
            [:h2 {:class ["text-2xl" "font-bold" "mt-8" "mb-4"]} "Your Ratings"]
            [:ul {:class ["bg-white" "rounded-lg" "border" "border-slate-200" "p-4"]}
             (map rated-movie-row rated-movies)])))
      (list
        [:h2 {:class ["text-2xl" "font-bold" "mb-4"]} "Top Rated Movies"]
        (recommendations-div recs nil)))))

(defn- auth-form-page [title action button-text errors fields]
  (base nil
    [:div {:class ["max-w-sm" "mx-auto" "mt-16"]}
     [:h1 {:class ["text-2xl" "font-bold" "mb-6"]} title]
     (when (seq errors)
       [:div {:class ["bg-red-50" "border" "border-red-200" "rounded" "p-3" "mb-4"]}
        (for [e errors]
          [:p {:class ["text-red-700" "text-sm"]} e])])
     [:form {:method "post" :action action
             :class ["bg-white" "border" "border-slate-200" "rounded-lg" "p-6" "shadow-sm"]}
      (csrf-input)
      fields
      [:button {:type "submit"
                :class ["w-full" "bg-slate-900" "hover:bg-slate-800" "text-white"
                        "py-2" "rounded" "mt-4"]}
       button-text]]]))

(defn- input-field [id label input-type]
  (list
    [:label {:for id :class ["block" "text-sm" "font-medium" "mb-1"]} label]
    [:input {:type input-type :id id :name id :required true
             :class ["w-full" "border" "border-slate-300" "rounded" "px-3" "py-2"
                     "mb-4" "focus:outline-none" "focus:ring-2" "focus:ring-slate-400"]}]))

(defn signup-page
  "Sign-up form page."
  [errors]
  (auth-form-page "Create Account" "/signup" "Sign up" errors
    (list
      (input-field "email" "Email" "email")
      (input-field "password" "Password (min 8 chars)" "password"))))

(defn login-page
  "Sign-in form page."
  [errors]
  (auth-form-page "Sign In" "/login" "Sign in" errors
    (list
      (input-field "email" "Email" "email")
      (input-field "password" "Password" "password"))))

(defn error-page
  "Generic error page."
  [text]
  (base nil
    [:div {:class ["mt-56" "text-center"]}
     [:h1 {:class ["text-5xl"]} text]]))
