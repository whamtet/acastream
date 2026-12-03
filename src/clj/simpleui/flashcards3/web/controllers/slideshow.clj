(ns simpleui.flashcards3.web.controllers.slideshow
  (:require
    [simpleui.flashcards3.web.controllers.img-search :as img-search]
    [simpleui.flashcards3.web.controllers.local :as local]
    [simpleui.flashcards3.web.controllers.slideshow.delete :as delete]
    [simpleui.flashcards3.web.controllers.util :as util])
  (:import
    java.util.Date))

(def temp-slideshow (atom {:slides [] :notes [] :updated (Date.)}))

(defn add-slideshow [query-fn slideshow_name]
  (or
   (:slideshow_id (query-fn :get-slideshow-name {:slideshow_name slideshow_name}))
   (-> (query-fn :insert-slideshow {:slideshow_name slideshow_name})
       first
       :slideshow_id)))

(defn add-from-temp [query-fn slideshow_name]
  (or
   (:slideshow_id (query-fn :get-slideshow-name {:slideshow_name slideshow_name}))
   (let [details (-> @temp-slideshow (dissoc :updated) pr-str)
         new-id (-> (query-fn :insert-from-temp {:slideshow_name slideshow_name :details details})
                    first
                    :slideshow_id)]
     (reset! temp-slideshow {:slides [] :notes [] :updated (Date.)})
     new-id)))

(defn- group-by-textbook [s]
  (util/group-by-other #(re-find #"\w+" (:slideshow_name %)) s))
(defn get-slideshows [query-fn tab]
  (let [grouped (group-by-textbook (query-fn :get-slideshows {}))]
    [(->> tab
          grouped
          (sort-by :slideshow_name util/compare-names)
          (map #(update % :details delete/read-details)))
     (->> grouped keys sort)]))

(defn get-slideshows-flat [query-fn]
  (update-vals
   (group-by-textbook (query-fn :get-slideshows-flat {}))
   #(sort-by :slideshow_name util/compare-names %)))

(defn- recent? [x]
  (and x
       (<
        (.getTime (java.util.Date.))
        (+ (.getTime x)
           (* 1000 60 60 24 2)))))
(defn- compare-updated-name
  [{n1 :slideshow_name {u1 :updated} :details}
   {n2 :slideshow_name {u2 :updated} :details}]
  (cond
    ;; recent decending
    (and (recent? u1) (recent? u2)) (compare u2 u1)
    (recent? u1) -1
    (recent? u2) 1
    :else ;; name ascending
    (compare n1 n2)))

(defn get-slideshows-summary [query-fn]
  (->> (query-fn :get-slideshows {})
       (map #(update % :details delete/read-details))
       (sort-by identity compare-updated-name)))

(defn- get-slideshow-details [query-fn slideshow_id]
  (-> (query-fn :get-slideshow {:slideshow_id slideshow_id})
      :details
      delete/read-details))
(defn get-slideshow-details2 [query-fn slideshow_id]
  (-> (query-fn :get-slideshow {:slideshow_id slideshow_id})
      (update :details delete/read-details)))

(defn expired? [^Date date]
  (> (- (System/currentTimeMillis) (.getTime date))
     (* 20 60 1000)))
(defn add-to-temp [query-fn slideshow_id i]
  (let [{:keys [slides notes]} (get-slideshow-details query-fn slideshow_id)]
    (when-let [slide (get slides i)]
      (let [note (get notes i)]
        (-> temp-slideshow
            (swap!
             (fn [{:keys [slides notes updated]}]
               (if (expired? updated)
                 {:slides [slide]
                  :notes [note]
                  :updated (Date.)}
                 {:slides (conj slides slide)
                  :notes (conj notes note)
                  :updated (Date.)})))
            :slides
            count)))))

(defn has-temp? []
  (-> @temp-slideshow :slides not-empty))

(defn get-slideshow-slides [query-fn slideshow_id]
  (:slides
    (get-slideshow-details query-fn slideshow_id)))
(defn get-slideshow-slides-large [query-fn slideshow_id]
  (map second (get-slideshow-slides query-fn slideshow_id)))

(defn get-slideshow-notes [query-fn slideshow_id]
  (:notes
    (get-slideshow-details query-fn slideshow_id)))
(defn get-slideshow-note [query-fn slideshow_id]
  (rand-nth
   (get-slideshow-notes query-fn slideshow_id)))
(defn get-slideshow-slides-edit [query-fn slideshow_id]
  (let [{:keys [slides notes]} (get-slideshow-details query-fn slideshow_id)]
    (map (fn [[medium] note] [medium note]) slides notes)))
(defn get-slideshow-slides-notes [query-fn slideshow_id]
  (let [{:keys [slides notes]} (get-slideshow-details query-fn slideshow_id)]
    (map list slides notes)))

(defn get-slideshow-name [query-fn slideshow_id]
  (:slideshow_name (query-fn :get-slideshow {:slideshow_id slideshow_id})))

(defn update-slideshow-name [query-fn slideshow_id slideshow_name]
  (query-fn :slideshow-name {:slideshow_id slideshow_id :slideshow_name slideshow_name}))

(defn- slideshow-details [query-fn slideshow_id details]
  (query-fn :slideshow-details {:slideshow_id slideshow_id :details (pr-str details)}))

(defn duplicate-slideshow [query-fn slideshow_id]
  (when-let [{:keys [slideshow_name details]} (query-fn :get-slideshow {:slideshow_id slideshow_id})]
    (let [[{:keys [slideshow_id]}] (query-fn :insert-slideshow {:slideshow_name (str slideshow_name " Copy")})]
      (query-fn :slideshow-details {:slideshow_id slideshow_id :details details})
      slideshow_id)))

(defn delete-slideshow [query-fn slideshow_id]
  (query-fn :slideshow-delete {:slideshow_id slideshow_id})
  (delete/clean-files query-fn))

(defn- update-slides [query-fn slideshow_id f & args]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides #(apply f % args))
        (update $ :notes #(apply f % args))
        (slideshow-details query-fn slideshow_id $)))

(defn- precat [v x]
  (vec (concat x v)))

(defn conj-slideshow [query-fn slideshow_id x]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides conj x)
        (update $ :notes conj "")
        (slideshow-details query-fn slideshow_id $)))
(defn conj-langeek [query-fn slideshow_id q]
  (when-let [photo (img-search/get-langeek q)]
    (as-> (get-slideshow-details query-fn slideshow_id) $
          (update $ :slides precat [[photo photo]])
          (update $ :notes precat [q])
          (slideshow-details query-fn slideshow_id $))))

(defn- conj-slideshow-note [query-fn slideshow_id slide note]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides conj slide)
        (update $ :notes conj note)
        (assoc $ :updated (Date.))
        (slideshow-details query-fn slideshow_id $)))
(defn conj-qr [query-fn slideshow_id qr]
  (let [qr2 (str "qr://" qr)]
    (as-> (get-slideshow-details query-fn slideshow_id) $
          (update $ :slides conj [qr2 qr2])
          (update $ :notes conj qr)
          (slideshow-details query-fn slideshow_id $))))
(defn shuffle-slides [query-fn slideshow_id]
  (let [details (get-slideshow-details query-fn slideshow_id)
        indices (-> details :slides count range shuffle)]
    (as-> details $
          (update $ :slides #(mapv % indices))
          (update $ :notes #(mapv % indices))
          (assoc $ :updated (Date.))
          (slideshow-details query-fn slideshow_id $))))
(defn reverse-slides [query-fn slideshow_id]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides #(-> % rseq vec))
        (update $ :notes #(-> % rseq vec))
        (assoc $ :updated (Date.))
        (slideshow-details query-fn slideshow_id $)))

(defn concat-slideshow [query-fn slideshow_id images]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides into (reverse (local/convert images)))
        (update $ :notes into (repeat (count images) ""))
        (slideshow-details query-fn slideshow_id $)))

(defn concat-slideshow2 [query-fn slideshow_id images]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :slides precat (local/convert images))
        (update $ :notes precat (repeat (count images) ""))
        (slideshow-details query-fn slideshow_id $)))

(defn slideshow-note [query-fn slideshow_id i note]
  (as-> (get-slideshow-details query-fn slideshow_id) $
        (update $ :notes assoc i note)
        (slideshow-details query-fn slideshow_id $)))

(defn- move-up-v [v i]
  (if (pos? i)
    (-> v
        (assoc (dec i) (v i))
        (assoc i (v (dec i))))
    (conj (subvec v 1) (v 0))))
(defn- move-down-v [v i]
  (if (< i (dec (count v)))
    (-> v
        (assoc i (v (inc i)))
        (assoc (inc i) (v i)))
    (vec
     (conj (butlast v) (peek v)))))

(defn- del-v [v i]
  (vec
   (concat
    (subvec v 0 i)
    (subvec v (inc i)))))

(defn up-slideshow [query-fn slideshow_id i]
  (update-slides query-fn slideshow_id move-up-v i))
(defn down-slideshow [query-fn slideshow_id i]
  (update-slides query-fn slideshow_id move-down-v i))
(defn delete-slide [query-fn slideshow_id i]
  (update-slides query-fn slideshow_id del-v i)
  (delete/clean-files query-fn))

(defn copy-slide [query-fn slideshow_id i to-move]
  (let [{:keys [slides notes]} (get-slideshow-details query-fn slideshow_id)]
    (conj-slideshow-note query-fn to-move
                         (slides i)
                         (notes i))))

(defn jtd-images [query-fn slideshow_id]
  (->> (get-slideshow-slides query-fn slideshow_id)
       count
       range
       shuffle))

(defn jtd [query-fn slideshow_id images]
  (map (get-slideshow-slides query-fn slideshow_id) images))
(defn jtd-words [query-fn slideshow_id images]
  (map (get-slideshow-notes query-fn slideshow_id) images))

(defn get-slideshow-shuffled [query-fn slideshow_id order]
  (when-let [slides (not-empty (get-slideshow-slides query-fn slideshow_id))]
    (let [[i & rest] (or order (-> slides count range shuffle))]
      [(nth slides i) rest])))

(defn rot-slide [query-fn slideshow_id i]
  (let [local_id (-> (get-slideshow-slides query-fn slideshow_id) (get i) first)]
    (local/rotate-img local_id)
    local_id))

(defn local-files [query-fn slideshow_id]
  (map #(-> % first local/input-file) (get-slideshow-slides query-fn slideshow_id)))

(defn local-file [query-fn slideshow_id i]
  (nth (local-files query-fn slideshow_id) i))
