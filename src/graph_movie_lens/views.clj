(ns graph-movie-lens.views
  "Hiccup HTML views: layout, auth forms, recommendations, and rating UI."
  (:require [manifest-edn.core :as manifest]
            [ring.middleware.anti-forgery :refer [*anti-forgery-token*]]))

(def ^:private rating-labels
  {1 "差" 2 "普通" 3 "好" 4 "很好" 5 "極佳"})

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
        [:a {:href "/ratings"
             :class ["text-sm" "text-slate-300" "hover:text-white"]}
         "我的評分"]
        [:span {:class ["text-slate-600"]} "|"]
        [:span {:class ["text-slate-300" "text-sm"]} (:email user)]
        [:form {:method "post" :action "/logout"}
         (csrf-input)
         [:button {:type "submit"
                   :class ["text-sm" "bg-slate-700" "hover:bg-slate-600"
                           "px-3" "py-1" "rounded"]}
          "登出"]])
      (list
        [:a {:href "/login"
             :class ["text-sm" "hover:text-slate-300"]} "登入"]
        [:a {:href "/signup"
             :class ["text-sm" "bg-emerald-600" "hover:bg-emerald-500"
                     "px-3" "py-1" "rounded"]}
         "註冊"]))]])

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
              :defer true}]
    [:script {:type "text/javascript"
              :src (manifest/asset "js/alpinejs.min.js")
              :defer true}]]])

(defn- rating-form [movie-id]
  [:form {:hx-post "/rate"
          :hx-swap "outerHTML"
          :hx-target (str "#movie-" movie-id)
          :class ["mt-3"]}
   (csrf-input)
   [:input {:type "hidden" :name "movie-id" :value movie-id}]
   [:p {:class ["text-xs" "text-slate-400" "mb-2"]} "你的評分："]
   [:div {:class ["flex" "gap-2" "flex-wrap"]}
    (for [n (range 1 6)]
      [:div {:class ["flex" "flex-col" "items-center" "gap-1"]}
       [:button {:type "submit"
                 :name "rating"
                 :value (str n)
                 :class ["w-9" "h-9" "rounded-full" "border-2"
                         "border-slate-300" "text-slate-600" "text-sm" "font-semibold"
                         "hover:border-emerald-500" "hover:bg-emerald-50"
                         "hover:text-emerald-700" "transition-colors" "cursor-pointer"]}
        (str n)]
       [:span {:class ["text-xs" "text-slate-400"]}
        (rating-labels n)]])]])

(defn- movie-card [movie user]
  (let [movie-id (:movie-id movie)]
    [:div {:id (str "movie-" movie-id)
           :class ["bg-white" "border" "border-slate-200" "rounded-lg"
                   "p-4" "shadow-sm"]
           :x-data "{ open: false }"}
     [:div {:class ["flex" "justify-between" "items-start"]}
      [:h3 {:class ["font-semibold" "text-slate-900"]} (:title movie)]
      (when user
        [:button {"@click" "open = !open"
                  :x-show "!open"
                  :class ["text-sm" "text-emerald-600" "hover:text-emerald-800"
                          "font-medium" "shrink-0" "ml-4" "cursor-pointer"]}
         "評分"])]
     (when user
       [:div {:x-show "open"}
        (rating-form movie-id)])
     (when-not user
       [:p {:class ["text-sm" "text-slate-500" "mt-1"]}
        (str "平均評分：" (format "%.2f" (double (:avg-rating movie))))])]))

(defn recommendation-list
  "HTML fragment for the recommendation list — used as HTMX partial."
  [recs user]
  (if (seq recs)
    [:div {:class ["grid" "gap-3"]}
     (for [m recs]
       (movie-card m user))]
    [:p {:class ["text-slate-500" "italic"]}
     (if user
       "還沒有推薦電影——先評幾部電影，系統就能找出你的喜好！"
       "暫無熱門電影資料。")]))

(defn recommendations-div
  "Recommendations section with manual refresh button."
  [recs user]
  [:div
   (when user
     [:div {:class ["flex" "justify-end" "mb-3"]}
      [:button {:hx-get "/recommendations"
                :hx-target "#rec-list"
                :hx-swap "innerHTML"
                :hx-indicator "#refresh-spinner"
                :class ["text-sm" "text-slate-500" "hover:text-slate-700"
                        "flex" "items-center" "gap-1" "cursor-pointer"]}
       [:span {:id "refresh-spinner"
               :class ["htmx-indicator"]} "⟳"]
       "重新推薦"]])
   [:div#rec-list
    (recommendation-list recs user)]])

(defn home-page
  "Full home page. Shows top-rated for guests; CF recs for logged-in users."
  [user recs]
  (base user
    (if user
      (list
        [:h2 {:class ["text-2xl" "font-bold" "mb-4"]} "為你推薦"]
        (recommendations-div recs user))
      (list
        [:h2 {:class ["text-2xl" "font-bold" "mb-4"]} "熱門電影"]
        (recommendations-div recs nil)))))

(defn- star-display [n]
  (str (apply str (repeat n "★"))
       (apply str (repeat (- 5 n) "☆"))))

(defn ratings-page
  "Page showing all movies the user has rated."
  [user rated-movies]
  (base user
    [:h2 {:class ["text-2xl" "font-bold" "mb-6"]} "我的評分"]
    (if (seq rated-movies)
      [:div {:class ["bg-white" "rounded-lg" "border" "border-slate-200" "shadow-sm"]}
       [:table {:class ["w-full"]}
        [:thead
         [:tr {:class ["border-b" "border-slate-200"]}
          [:th {:class ["text-left" "px-4" "py-3" "text-sm" "font-semibold"
                        "text-slate-500"]}
           "電影"]
          [:th {:class ["text-right" "px-4" "py-3" "text-sm" "font-semibold"
                        "text-slate-500"]}
           "評分"]]]
        [:tbody
         (for [{:keys [title rating]} rated-movies]
           [:tr {:class ["border-b" "border-slate-100" "last:border-0"]}
            [:td {:class ["px-4" "py-3"]} title]
            [:td {:class ["px-4" "py-3" "text-right"]}
             [:span {:class ["text-yellow-500" "font-mono"]}
              (star-display rating)]
             [:span {:class ["ml-2" "text-sm" "text-slate-400"]}
              (rating-labels rating)]]])]]]
      [:p {:class ["text-slate-500" "italic"]}
       "你還沒有評分任何電影。"
       [:a {:href "/" :class ["text-emerald-600" "hover:underline" "ml-1"]}
        "回首頁開始評分！"]])))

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
  (auth-form-page "建立帳號" "/signup" "註冊" errors
    (list
      (input-field "email" "Email" "email")
      (input-field "password" "密碼（至少 8 個字元）" "password"))))

(defn login-page
  "Sign-in form page."
  [errors]
  (auth-form-page "登入" "/login" "登入" errors
    (list
      (input-field "email" "Email" "email")
      (input-field "password" "密碼" "password"))))

(defn error-page
  "Generic error page."
  [text]
  (base nil
    [:div {:class ["mt-56" "text-center"]}
     [:h1 {:class ["text-5xl"]} text]]))
