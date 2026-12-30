# `core:isolation`

> Per-app cookie and WebView profile isolation: each PWA lives in its own sandbox

## Overview

`core:isolation` ensures that every web app installed in Shellify is fully isolated from every other. Cookies, localStorage, IndexedDB, and the HTTP cache cannot leak between apps. The implementation strategy differs by API level: Android 13+ uses first-class WebView Profiles; older devices fall back to an encrypted per-app cookie jar.

- Namespace: `io.shellify.core.isolation`
- Convention plugin: `shellify.android.library`

## Purpose

- Prevent cross-app cookie and storage leakage
- Provide session save/restore so users resume exactly where they left off
- Enable one-tap "clear app data" scoped to a single web app
- Handle both modern (API 33+) and legacy (API 23–32) devices transparently

## Key Classes / Files

| Class | Description |
|---|---|
| `IsolationManager` | Central coordinator. Selects the isolation strategy at runtime based on the device API level and exposes a single, unified API for all callers. |
| `WebViewProfileManager` | Android 13+ only. Calls `WebView.setProfileDirectoryPath()` to assign a dedicated on-disk profile directory per `isolationId`. Cookies, localStorage, IndexedDB, and the HTTP cache are all scoped to that directory automatically by WebKit. |
| `CookieJarManager` | API 23–32 fallback. Encrypts cookies using `CryptoManager` (from `core:crypto`) and persists them to a per-`isolationId` SQLite table. Restores cookies before each page load and saves them after each session end. |
| `IsolatedDataCleaner` | Decides which partitions a "remove data" action clears: the app's private one, its category's shared space, or all of them. The app's remembered client certificates go with them. `onClearing` tells the host first, which stops sound that still plays from that partition. Clear/delete/wipe actions outside the running session go through it, not through `IsolationManager.clearData` directly. |

`ProfileStore` is `@UiThread`: `WebViewProfileManager` always calls it on `Dispatchers.Main`. Called elsewhere it throws, and the data would silently stay on disk. A profile already loaded in the process cannot be deleted, so it is emptied in place and its directory remains. Incognito partitions carry the `incognito_` prefix (`IsolationManager.newIncognitoId()`), so the first profile attached in the next process deletes whatever an earlier incognito session left, including after a killed process.

### IsolationManager API

```kotlin
// Must be called BEFORE adding the WebView to the view hierarchy
suspendFun attachProfile(webView: WebView, isolationId: String)

// Must be called BEFORE loadUrl: suspends on API < 33 while cookies are restored
suspend fun restoreSession(isolationId: String)

// Call when user navigates away or the activity pauses
suspend fun onSessionEnd(isolationId: String, visitedUrls: List<String>)

// Ends an alwaysIncognito session: clears its ephemeral partition instead of saving it
fun discardSession(isolationId: String)

// Returns once the cookies of closed sessions are on disk; call before ending the process
suspend fun awaitSaved()

// Wipes the entire profile/cookie jar for this app
suspend fun clearData(isolationId: String)
```

**Call order is critical.** Violating the order leads to cookies belonging to the wrong app or to data loss:

```
attachProfile(webView, id) → restoreSession(id) → loadUrl(...) → onSessionEnd(id, urls)
```

## Dependencies

```kotlin
// core/isolation/build.gradle.kts
dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:crypto"))
    implementation(project(":core:engine"))
    implementation("androidx.webkit:webkit:<version>")
}
```

## Usage

**Typical usage inside a WebView host Fragment/Activity:**

```kotlin
// 1. Before attaching WebView to layout
isolationManager.attachProfile(webView, app.isolationId)

// 2. Before loading the start URL
isolationManager.restoreSession(app.isolationId)
webView.loadUrl(app.startUrl)

// 3. When leaving the screen
isolationManager.onSessionEnd(app.isolationId, webView.visitedUrls)

// 4. User-triggered "clear data" from settings
isolationManager.clearData(app.isolationId)
```

**Checking isolation strategy at runtime:**

```kotlin
val strategy = if (Build.VERSION.SDK_INT >= 33) "WebView Profile" else "Encrypted CookieJar"
```

## Mermaid Diagram

```mermaid
flowchart TD
    Start([attachProfile called]) --> ApiCheck{API level?}

    ApiCheck -->|API 33+| ProfilePath[WebViewProfileManager\nsetProfileDirectoryPath]
    ApiCheck -->|API 23–32| CookieJarPath[CookieJarManager\nload encrypted cookies from SQLite]

    ProfilePath --> RestoreProfile[WebKit manages cookies,\nlocalStorage, IndexedDB, cache]
    CookieJarPath --> RestoreCookies[Inject cookies into CookieManager\nbefore loadUrl]

    RestoreProfile --> LoadUrl([loadUrl])
    RestoreCookies --> LoadUrl

    LoadUrl --> Session[User browses...]

    Session --> SessionEnd([onSessionEnd])

    SessionEnd -->|API 33+| ProfileSave[Profile persisted automatically\nby WebKit]
    SessionEnd -->|API 23–32| CookieSave[Read CookieManager\nencrypt + save to SQLite]

    ProfileSave --> ClearCheck{clearData?}
    CookieSave --> ClearCheck

    ClearCheck -->|Yes| ClearAll[Delete profile dir\nor wipe SQLite rows]
    ClearCheck -->|No| Done([Done])
    ClearAll --> Done
```

## Configuration

| Item | Notes |
|---|---|
| Minimum API for WebView Profiles | API 33 (Android 13) |
| Legacy fallback | API 23–32 via `CookieJarManager` |
| Cookie encryption | Delegated to `core:crypto` (`CryptoManager`): Android Keystore-backed |
| SQLite table | One row per cookie per `isolationId` |
| `isolationId` format | UUID assigned at PWA creation time; stored in `core:domain` `WebApp` entity |
| Shared space (per category) | When a `Category` has `sharedSpace = true`, `ResolveIsolationIdUseCase` (in `core:domain`) returns the category's `cat_<id>` partition key instead of the app's own `isolationId`, so all apps in that category share cookies/storage. Resolution happens in `feature:webview` before the profile is attached; the manager itself is unchanged. Open sessions follow later changes through `ObserveSessionPartitionUseCase`. `alwaysIncognito` overrides shared space (ephemeral wins), and an app with Tor or a proxy always keeps its own partition, so its logins never mix with apps on another route. |

### What gets cleared

| Action | Private partition | Shared space |
|---|---|---|
| Clear data (home, settings, control center), wipe-and-unlock, remove password | yes | yes, if the app uses it (siblings are logged out too) |
| Delete app | yes | only when no other app uses it |
| Delete category / all categories | no | yes |
| Delete all apps, panic wipe | all | all, including categories whose toggle is now off |
| Restore a backup | no | all (a restored category can reuse a local category's id) |
| Turn the toggle off, or move an app out | no | no |

**Consumers:** `feature:home` and `feature:category` (via `IsolatedDataCleaner`), `feature:webview` (attaches profiles and restores sessions), `feature:settings` (clear data action), `core:backup` (exports/imports cookie jars and WebView profiles).
