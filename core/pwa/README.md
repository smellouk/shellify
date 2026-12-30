# `core:pwa`

> PWA manifest fetching, parsing, and smart icon selection for any web URL

## Overview

`core:pwa` is the intelligence layer that transforms a raw URL into a fully-described web app. It fetches the page HTML, extracts the W3C Web App Manifest link, downloads and parses the manifest JSON, and applies a priority-ordered icon selection algorithm to find the best icon. When no manifest is present, it falls back to Open Graph tags and favicons.

- Namespace: `io.shellify.core.pwa`
- Convention plugin: `shellify.android.library`

## Purpose

- Automate PWA metadata discovery so users only have to paste a URL
- Select the highest-quality icon automatically (maskable → largest → any)
- Extract theme and background colors to drive Material You theming
- Provide a favicon + dynamic color path for sites without a manifest

## Key Classes / Files

| Class | Description |
|---|---|
| `PwaAnalyzer` | Main entry point. Orchestrates the full fetch-parse-select pipeline. Uses the Mozilla user-agent string for compatibility with sites that serve richer manifests to non-Chrome browsers. |
| `PwaManifest` | Data class holding the parsed manifest fields: `name`, `shortName`, `startUrl`, `icons: List<PwaIcon>`, `themeColor`, `backgroundColor`, `display`. Includes `bestIconUrl()`. |
| `FaviconFetcher` | Downloads the site favicon as a `Bitmap` and runs dynamic color extraction (via Material You's `Palette`) to propose a `themeColor` when none is declared in the manifest. Sends the global default user agent; for "System default" the one of the System WebView. |
| `OnionGuard` | Keeps `.onion` addresses off the direct route. |
| `SiteRouter` | Chooses between a direct request, Tor and the app's own proxy, depending on the app the site belongs to. |

### `PwaManifest.bestIconUrl()` selection algorithm

1. Filter out icons whose `purpose` is `monochrome` only
2. Prefer icons with `purpose` containing `maskable`
3. Among remaining candidates, select the largest by declared pixel size
4. If no size is declared, fall back to any icon
5. Final fallback: the first icon in the original list

### Fallback chain when no manifest is found

| Priority | Source |
|---|---|
| 1 | `<link rel="manifest">` → manifest JSON |
| 2 | `<meta property="og:title">` + `<link rel="apple-touch-icon">` |
| 3 | `/favicon.ico` via `FaviconFetcher` |

## Dependencies

```kotlin
// core/pwa/build.gradle.kts
dependencies {
    api(project(":core:domain"))
    implementation("com.squareup.okhttp3:okhttp:<version>")
    implementation("com.google.code.gson:gson:<version>")
}
```

## Usage

**Analyzing a URL before adding a PWA:**

```kotlin
val result: PwaAnalysisResult = pwaAnalyzer.analyze("https://example.com")

when (result) {
    is PwaAnalysisResult.Success -> {
        val manifest = result.manifest
        println("Name: ${manifest.name}")
        println("Icon: ${manifest.bestIconUrl()}")
        println("Theme: ${manifest.themeColor}")
    }
    is PwaAnalysisResult.NoManifest -> {
        // Fallback metadata available in result.fallback
    }
    is PwaAnalysisResult.Error -> showError(result.message)
}
```

**Adding a custom icon override (bypasses bestIconUrl):**

```kotlin
// Pass a user-selected SimpleIconEntry from core:iconpack instead
val iconUrl = simpleIconEntry.svgString
```

## Mermaid Diagram

```mermaid
flowchart TD
    URL([Input URL]) --> HEAD[HEAD request\ncheck reachability]
    HEAD -->|reachable| GET[GET HTML page\nwith Mozilla UA]
    HEAD -->|unreachable| Error([Return Error])

    GET --> ExtractManifest{manifest link\nfound in HTML?}

    ExtractManifest -->|Yes| FetchManifest[Fetch manifest JSON]
    ExtractManifest -->|No| OGFallback[Extract og:title\n+ apple-touch-icon]

    FetchManifest --> ParseManifest[Parse name, startUrl,\nicons, themeColor, display]
    ParseManifest --> BestIcon[bestIconUrl:\nfilter monochrome\nprefer maskable\nlargest size]

    OGFallback --> FaviconFetch[FaviconFetcher\ndownload favicon]
    FaviconFetch --> ColorExtract[Dynamic color\nextraction via Palette]

    BestIcon --> Result([PwaAnalysisResult.Success])
    ColorExtract --> Result
```

## Configuration

| Item | Notes |
|---|---|
| User-agent for fetch | Mozilla/5.0 compatible string (set in `PwaAnalyzer`) |
| Manifest field parsing | Gson; unknown fields are silently ignored |
| Icon size parsing | Parses `"192x192"` WxH strings; falls back to 0 if unparseable |
| `display` modes supported | `standalone`, `fullscreen`, `minimal-ui`, `browser` |
| Network timeout | 10 s for the manifest, 8 s for icons, 30 s for both through Tor |

**Consumers:** `feature:add` (URL analysis on the add screen), `feature:home` (icon display in the app grid), `feature:shortcuts` (shortcut icon rendering).

## Tor / .onion URL handling (Phase 2, Plan 05)

Requests about the site of a saved app take the route that `SiteRouter.route(app)` hands out:

- **Tor off, or an app that is not saved yet:** `SiteRoute.Direct`.
- **Tor on:** `SiteRoute.Tor`, a SOCKS proxy on the port of Shellify's own daemon. Manifest, icons and redirects
  all go through it, and host names are resolved by Tor. `SiteRouter` waits for Tor through `TorAccess`
  (implemented in `app` by `TorManagerAccess`). If Tor is not connected in time, it throws `TorUnavailableException`
  and nothing is requested. There is no direct fallback, and Google's favicon service is not asked.
- **Own proxy:** `SiteRoute.Custom`. The proxy resolves the host names (SOCKS5 and HTTP), a login is sent only to an
  HTTP proxy that asks for it, and if the proxy fails, nothing is requested directly.

Pass the route to `PwaAnalyzer.analyze` and `FaviconFetcher.fetch`. Both derive their client from the existing one with
`newBuilder()`. Cancelling the calling coroutine ends a request that is under way.

Both also take `allowHttp`, the setting of the app. Without it no plain HTTP request is sent, also not after a redirect
(`SiteRequests.kt`). See `isPlainHttpBlocked` in `core/domain/README.md` for the hosts that are always allowed.

On the direct route, `.onion` hosts are never looked up or contacted (`OnionGuard.kt`). This also covers redirects, icon
addresses from a manifest and a proxy set in the network settings. Google's favicon service is not asked about them on
any route. An `.onion` address in the form for a **new** app therefore gives no preview, because that app has no Tor
setting yet. It can still be saved.

Two protocol-resolution fixes were applied so that onion-service HTML that uses protocol-relative
URLs (`//host.onion/...`) is not silently upgraded to `https://`:

- `extractManifestUrl`: `//...` now inherits the base URL's scheme via `extractScheme()`.
- `resolveUrl`: same fix.

`extractOrigin(url)` is now `internal @VisibleForTesting` so unit tests can verify the
scheme-preservation behavior directly without going through the full network stack.
