# ForgeHub 📱

**ForgeHub** is a native, modern Android client for [Forgejo](https://forgejo.org) (v16, v17+), designed to deliver a GitHub-like mobile experience with first-class support for **Releases**, **Release Assets / APK Downloads**, **Issues**, **Pull Requests**, and **Code Browsing**.

---

## Features

* **Releases & Binary Asset Downloader (Priority Feature):**
  * Displays repository releases with version tags, "Latest", and "Pre-release" chips.
  * Formatted release notes and changelog markdown.
  * Direct downloads for release assets (APKs, ZIPs, EXEs, tarballs, mapping files) via Android's native `DownloadManager` with notification progress.
  * One-tap install workflow for downloaded `.apk` release assets.
* **Repositories Explorer:**
  * Fast search and filter across all repositories, forks, and private repos.
  * Direct "Releases" shortcut button on every repository card.
  * Star, fork, and watcher counters with default branch indicators.
* **Issues & Pull Requests:**
  * Open / Closed / Merged state filters.
  * Author, comments count, label pills with custom colors.
* **Code & Directory Browser:**
  * Branch switcher and directory tree explorer.
  * Syntax-formatted file viewer for source files and raw assets.
* **Modern GitHub-inspired Aesthetic:**
  * GitHub Dark and Light themes with Material 3 styling.
  * Native Jetpack Compose UI with smooth navigation and transitions.
* **Privacy & Security:**
  * Direct communication with your Forgejo REST API (`/api/v1/`).
  * No intermediary backend, analytics, or third-party trackers.
  * Personal Access Tokens stored securely via Jetpack DataStore.

---

## Tech Stack

* **UI:** Jetpack Compose + Material 3 (GitHub Slate & Light themes)
* **Architecture:** Single Activity with Jetpack Navigation Compose
* **Networking:** OkHttp 4.12 with coroutines + Kotlinx Serialization
* **Storage:** Jetpack DataStore Preferences
* **Download Engine:** Android `DownloadManager` with Bearer/Token auth headers
* **Platform:** Android 8.0+ (minSdk 26, compileSdk/targetSdk 36)

---

## Building

```bash
# Debug APK
./gradlew :app:assembleDebug

# Output APK location:
# app/build/outputs/apk/debug/app-debug.apk
```
