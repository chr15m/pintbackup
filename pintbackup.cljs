#!/usr/bin/env -S npx nbb
(ns pintbackup
  {:clj-kondo/config '{:lint-as {promesa.core/let clojure.core/let}}}
  (:require
    [clojure.tools.cli :as cli]
    [promesa.core :as p]
    ["fs/promises" :as fsp]
    ["fs" :as fs]
    ["path" :as path]
    [applied-science.js-interop :as j]
    [nbb.core :refer [*file*]]))

;;; Functions from pinview.data
(defn fetch-json [url]
  (println "Fetching JSON from" url)
  (p/let [res (js/fetch url)]
    (if (j/get res :ok)
      (.json res)
      (p/let [body (p/catch (.text res) (fn [_] ""))]
        (println "Error fetching" url)
        (println "Status:" (j/get res :status) (j/get res :statusText))
        (when (seq body) (println "Body:" body))
        nil))))

(defn fetch-user-pins [username]
  (let [url (str "https://api.pinterest.com/v3/pidgets/users/"
                 username "/pins/")]
    (fetch-json url)))

(defn get-unique-boards [user-pins]
  (->>
    (j/get-in user-pins [:data :pins])
    (map (fn [pin]
           [(j/get-in pin [:board :name])
            (j/get pin :board)]))
    (into {})))

(defn fetch-board [board]
  (let [url (str "https://api.pinterest.com/v3/pidgets/boards"
                 (j/get board :url) "pins/")]
    (fetch-json url)))

(defn get-biggest-pin-url [pin]
  (-> (j/get-in pin [:images :236x :url])
      (or "")
      (.replace "/236x/" "/1200x/")))
;;; End of functions from pinview.data

(defn file-exists? [path]
  ;(println "Checking for file:" path)
  (-> (fsp/access path fs/constants.F_OK)
      (p/then (fn [_]
                ;(println "File exists:" path)
                true))
      (p/catch (fn [_]
                 ;(println "File does not exist:" path)
                 false))))

(def cli-options
  [["-a" "--all" "Download all boards for the user"]
   ["-v" nil "Verbosity level"
    :id :verbosity
    :default 0
    :update-fn inc]
   ["-h" "--help" "Show this help"]])

(defn print-usage [summary]
  (println "Usage:")
  (println "  npx nbb download-pins.cljs <username> [board-name]")
  (println "  npx nbb download-pins.cljs <username> --all")
  (println)
  (println "Options:")
  (println summary))

(defn list-user-boards [username]
  (p/let [user-pins (fetch-user-pins username)]
    (if-not user-pins
      (println "Failed to fetch pins for user" username)
      (let [boards (get-unique-boards user-pins)]
        (println "Boards for" username ":")
        (doseq [board-name (keys boards)]
          (println " -" board-name))))))

(defn download-pin-assets [pin dir _verbosity]
  (p/let [pin-id (j/get pin :id)
          img-url (get-biggest-pin-url pin)
          url-parts (.split img-url "/")
          img-ext (when (and (last url-parts) (re-find #"\." (last url-parts))) (last (.split (last url-parts) ".")))
          json-filename (path/join dir (str pin-id ".json"))
          img-filename (when img-ext (path/join dir (str pin-id "." img-ext)))
          json-exists? (file-exists? json-filename)
          img-exists? (if img-filename (file-exists? img-filename) true)
          ;_ (println "Processing pin" pin-id)
          downloads 
          (p/all
            (cond-> []
              (not json-exists?)
              (conj (p/let [download (fsp/writeFile json-filename (js/JSON.stringify pin nil 2))]
                      (println "Saved JSON for pin" pin-id "to" json-filename)
                      download))

              (and img-filename (not img-exists?))
              (conj (p/do!
                      ;(println "Downloading image for pin" pin-id "from" img-url)
                      (p/let [img-res (js/fetch img-url)
                              img-buffer (.arrayBuffer img-res)
                              download (fsp/writeFile img-filename (js/Buffer.from img-buffer))]
                        (println "Saved image for pin" pin-id "to" img-filename)
                        download)))))]
    (if (seq downloads) 1 0)))

(defn download-board-pins [username board-name verbosity]
  (p/let [user-pins (fetch-user-pins username)]
    (if-not user-pins
      (println "Failed to fetch pins for user" username)
      (let [boards (get-unique-boards user-pins)
            board (get boards board-name)]
        (if-not board
          (println "Board" board-name "not found for user" username)
          (p/let [board-pins-response (fetch-board board)]
            (if-not board-pins-response
              (println "Failed to fetch pins for board" board-name)
              (let [pins (j/get-in board-pins-response [:data :pins])
                    dir (path/join username board-name)]
                (println "Found" (count pins) "pins on board" board-name)
                (p/let [_ (fsp/mkdir dir #js {:recursive true})
                        download-counts (p/all (for [pin pins]
                                                 (download-pin-assets pin dir verbosity)))
                        newly-downloaded (apply + download-counts)
                        all-files (fsp/readdir dir)
                        total-pins-in-folder (count (filter #(.endsWith % ".json") (js->clj all-files)))]
                  (println "Downloaded" newly-downloaded "new pins of" (count pins) "board pins." total-pins-in-folder "total pins in folder."))))))))))

(defn download-all-boards [username verbosity]
  (p/let [user-pins (fetch-user-pins username)]
    (if-not user-pins
      (println "Failed to fetch pins for user" username)
      (let [boards (get-unique-boards user-pins)
            board-names (keys boards)]
        (println "Found" (count board-names) "boards for user" username)
        (p/loop [remaining board-names]
          (when (seq remaining)
            (let [board-name (first remaining)]
              (println "\n=== Downloading board:" board-name "===")
              (p/let [_ (download-board-pins username board-name verbosity)]
                (p/recur (rest remaining))))))))))

(defn main [& args]
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)
        [username board-name] arguments]
    (cond
      errors
      (do
        (doseq [error errors]
          (println error))
        (print-usage summary)
        (js/process.exit 1))

      (:help options)
      (do
        (print-usage summary)
        (js/process.exit 0))

      (not username)
      (do
        (println "Error: username is required.")
        (print-usage summary)
        (js/process.exit 1))

      (and board-name (:all options))
      (do
        (println "Error: cannot specify both a board name and --all flag.")
        (print-usage summary)
        (js/process.exit 1))

      :else
      (let [verbosity (:verbosity options)]
        (when (> verbosity 0)
          (println "Running with options:" (pr-str options))
          (println "Arguments:" (pr-str arguments)))

        (cond
          (:all options)
          (download-all-boards username verbosity)

          board-name
          (download-board-pins username board-name verbosity)

          :else
          (list-user-boards username))))))

(defn get-args [argv]
  (if *file*
    (let [argv-clj (js->clj argv)
          argv-resolved (mapv
                          #(try (fs/realpathSync %)
                                (catch :default _e %))
                          argv-clj)
          script-idx (.indexOf argv-resolved *file*)]
      (when (>= script-idx 0)
        (not-empty (subvec argv-clj (inc script-idx)))))
    (not-empty (js->clj (.slice argv
                                (if
                                  (or
                                    (.endsWith
                                      (or (aget argv 1) "")
                                      "node_modules/nbb/cli.js")
                                    (.endsWith
                                      (or (aget argv 1) "")
                                      "/bin/nbb"))
                                  3 2))))))

(defonce started
  (-> (apply main (not-empty (get-args js/process.argv)))
      (p/catch (fn [err]
                 (println "An error occurred:" (or (.-stack err) err))
                 (js/process.exit 1)))))
