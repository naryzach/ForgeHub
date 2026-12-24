# ForgeHub 📱

**ForgeHub** is a native, modern Android client for [Forgejo](https://forgejo.org) (v16, v17+), designed to deliver a GitHub-like mobile experience with first-class support for **Releases**, **Release Assets / APK Downloads**, **Issues**, **Pull Requests**, and **Code Browsing**.

---

## Features

* **Releases & Binary Asset Downloader (Priority Feature):**
  * Displays repository releases with version tags, "Latest", "Pre-release" and "Draft" chips.
  * Formatted release notes and changelog markdown.
  * Direct downloads for release assets (APKs, ZIPs, EXEs, tarballs, mapping files) via Android's native `DownloadManager` with notification progress.
  * Downloaded `.apk` assets are saved to Downloads; tap the finished-download notification to open the installer (Android may ask you to allow installs the first time).
* **Repositories Explorer:**
  * Filters for sources and forks, seven ways to sort, and a search over the whole server.
  * Direct "Releases" shortcut button on every repository card.
  * The list, the search and the scroll position stay when you come back from a repository.
* **Issues & Pull Requests:**
  * Open / Closed / Merged state filters.
  * Author, date, number of comments, labels with their colors. A tap opens the page in the browser.
* **Code & Directory Browser:**
  * Branch switcher and directory tree explorer.
  * Viewer for text files with line numbers, for pictures and for Markdown as the server renders it. Everything else can be downloaded.
* **Modern GitHub-inspired Aesthetic:**
  * GitHub Dark and Light themes with Material 3 styling.
  * Native Jetpack Compose UI with smooth navigation and transitions.
* **Privacy & Security:**
  * Direct communication with your Forgejo REST API (`/api/v1/`).
  * No intermediary backend, analytics, or third-party trackers.
  * Signing in with a password lets the server make a token with read rights only (`read:repository`, `read:user`, `read:issue`). The password is not kept.
  * Tokens are encrypted with a key of the Android Keystore, excluded from backups and device transfers, and only sent to the Forgejo server you signed in to.
  * Plain `http://` servers are allowed (for example a server reached over a VPN); prefer `https://` for anything on the internet.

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

# Tests, with a pretend Forgejo on this computer. Pictures of all screens go to app/build/screens.
./gradlew :app:testDebugUnitTest

# Output APK location:
# app/build/outputs/apk/debug/app-debug.apk
```
