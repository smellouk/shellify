<h1 align="center">
  <img src="docs/icon.webp" alt="Shellify icon" width="192" height="192"/>
  <br>
  Shellify
</h1>

<p align="center"><strong>Use websites as apps, each one isolated, with its own ad blocking and lock.</strong></p>

<div align="center">

[![Latest release](https://img.shields.io/github/v/release/smellouk/shellify?style=flat&labelColor=D0E8FF&color=0076D6)](https://github.com/smellouk/shellify/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/smellouk/shellify/total?style=flat&labelColor=D0E8FF&color=0076D6)](https://github.com/smellouk/shellify/releases)
[![Stars](https://img.shields.io/github/stars/smellouk/shellify?style=flat&labelColor=D0E8FF&color=0076D6)](https://github.com/smellouk/shellify/stargazers)
[![License](https://img.shields.io/github/license/smellouk/shellify?style=flat&labelColor=D0E8FF&color=0076D6)](LICENSE)
[![CI](https://github.com/smellouk/shellify/actions/workflows/main.yml/badge.svg)](https://github.com/smellouk/shellify/actions/workflows/main.yml)

</div>

<div align="center">

[<img src="docs/get_github.png" alt="Get it on GitHub" width="45%" align="center">](https://github.com/smellouk/shellify/releases/latest)
[<img src="docs/get_obtainium.png" alt="Get it on Obtainium" width="45%" align="center">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.shellify.app%22%2C%22url%22%3A%22https%3A//github.com/smellouk/shellify%22%2C%22author%22%3A%22smellouk%22%2C%22name%22%3A%22Shellify%22%2C%22preferredApkIndex%22%3A0%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22filterReleaseNotesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22verifyLatestTag%5C%22%3Afalse%2C%5C%22dontSortReleasesList%5C%22%3Afalse%2C%5C%22useLatestAssetDateAsReleaseDate%5C%22%3Afalse%2C%5C%22trackOnly%5C%22%3Afalse%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22versionDetection%5C%22%3Atrue%2C%5C%22releaseDateAsVersion%5C%22%3Afalse%2C%5C%22useVersionCodeAsOSVersion%5C%22%3Afalse%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22invertAPKFilter%5C%22%3Afalse%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%2C%5C%22appName%5C%22%3A%5C%22Shellify%5C%22%2C%5C%22exemptFromBackgroundUpdates%5C%22%3Afalse%2C%5C%22skipUpdateNotifications%5C%22%3Afalse%2C%5C%22about%5C%22%3A%5C%22A%20local-first%20Android%20PWA%20launcher%20that%20wraps%20websites%20in%20isolated%20WebView%20containers%20with%20per-app%20ad%20blocking%2C%20biometric%20lock%2C%20and%20encrypted%20backup.%5C%22%2C%5C%22appAuthor%5C%22%3A%5C%22smellouk%5C%22%7D%22%2C%22overrideSource%22%3Anull%7D)

</div>

You want Reddit, Discord or Mastodon on your phone, but not their apps. Shellify puts the website on your home screen as an app instead. Each one keeps its own logins, away from your browser and from your other web apps. You can block common ads, ask for a fingerprint before it opens, or send it through Tor.

No account, no cloud, no analytics. Free and open source, for Android 8.0 and later.

<table>
<tr>
<td align="center" width="33%"><img src="docs/demo.gif" alt="Adding a website to Shellify and opening it from the home screen" width="240"></td>
<td align="center" width="33%"><img src="docs/assets/app-screenshot-light.png" alt="Shellify home screen with six web apps, light theme" width="240"></td>
<td align="center" width="33%"><img src="docs/assets/app-screenshot-dark.png" alt="Shellify home screen with six web apps, dark theme" width="240"></td>
</tr>
</table>

## How it works

1. Install Shellify and tap **+**.
2. Enter the address of a website. Shellify looks up its name, icon and color.
3. Choose what you need: ad blocking, lock, incognito, Tor and more.
4. Add it to your home screen and open it like any other app.

## Features

Items marked **1.5.0** are not in version 1.4.3.

### Keep sites apart

- **Isolation**: every web app has its own cookies, so you can use the same site with two accounts. On Android 13 or later, or with the GeckoView engine, storage and cache are separate too
- **Shared sign-in per category** (**1.5.0**): let the apps of one category share their logins, for example several sites that use the same account
- **Always incognito**: forget the site's data when the app is closed
- **Tor**: send a web app through Tor, `.onion` sites included. Needs GeckoView. Once you open a Tor app, all GeckoView apps use Tor until Shellify is closed completely

### Block and protect

- **Ad blocking**: with the System WebView engine, a small built-in list of common ad and tracking hosts, on or off per app, and an optional second list of trackers. GeckoView uses Mozilla's own tracking protection instead
- **App lock**: password, fingerprint or face, chosen per app. Shellify can clear an app's site data after 3 wrong passwords; this also removes the lock of that app
- **HTTPS only**: plain HTTP is refused, except on localhost and `.onion` sites
- **Screenshot protection**: optional, also hides Shellify's content in the recent apps screen
- **Network log**: see which addresses a web app contacted, and export the list
- **Emergency wipe**: delete all web apps and their data from the control center

### Use the web like an app

- **Home-screen shortcuts** with the site's icon, a brand icon or your own image. Your launcher's own shortcut menu offers them too (**1.5.0**)
- **Downloads** to the phone's Download folder and **file uploads** (**1.5.0**)
- **Share, copy or open a link** from the control center (**1.5.0**)
- **Links from other apps**: share a link to Shellify and it opens in the matching web app
- **Notifications** per app, with quiet hours and a history. Background notifications need GeckoView and a permanent notification
- **Reading mode**, **fullscreen**, **pull to refresh** and **user agent** (Chrome mobile, Chrome desktop, Safari or default)
- **Translation** into 18 languages with Google Translate. Off by default, because the text of the page is sent to Google
- **Two engines**: Android System WebView, or Mozilla GeckoView as an optional download

### Keep your setup

- **Encrypted backup**: one `.pwab` file, protected with your password, made by hand, weekly or monthly
- **Share a web app** as a link or QR code
- **Categories, search and themes** (light, dark, Material You)
- **English, French and Arabic**

### Known limits

- Ads that a site serves itself, such as sponsored posts in a feed, are not blocked.
- Websites can't use the camera, the microphone or your location, so voice and video calls don't work.
- Passkeys (**1.5.0**) don't work with Google Password Manager. Use another password manager instead, see [Passkeys](#passkeys).
- Tor hides your IP address, not who you are on a site where you sign in.

## Passkeys

From version **1.5.0**, websites can ask for a passkey. You need Android 14 or later, and a password manager that accepts Shellify. Each password manager decides that itself:

| Password manager | Works with Shellify? |
|---|---|
| Bitwarden (2025.10.0 or later) | Expected, after you tap **Trust** once |
| Keyguard | Expected, after you allow Shellify once |
| KeePassDX | Not expected, it only offers to trust apps that open web links |
| Google Password Manager | No, only browsers on [Google's list](https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json), and Shellify is not on it |
| Proton Pass | Not expected, it uses Google's list too |

Only the refusal by Google Password Manager has been confirmed on a real phone. The other rows come from [another project's check](https://github.com/theoden8/webspace_app/pull/198) of the source code of these apps. If you try one, please tell us in [#28](https://github.com/smellouk/shellify/issues/28).

**To use Bitwarden:**

1. Install Bitwarden and sign in.
2. In the Android settings, search for "passkeys" and choose Bitwarden as the preferred service.
3. Open the website in Shellify and create a passkey, or sign in with one.
4. When Bitwarden shows "Unrecognized browser", tap **Trust**.

A passkey saved in Google Password Manager can't be used in Shellify. Sign in another way, then add a new passkey for Bitwarden in the settings of the website.

With GeckoView, a sign-in without a usable passkey can stay pending. Go back and sign in another way.

## How it compares

Checked in December 2026 against each project's own pages. Things change, so look there too.

| | Shellify | [Native Alpha](https://github.com/cylonid/NativeAlphaForAndroid) | [Hermit](https://hermit.chimbori.com/) | [Chrome web app or shortcut](https://support.google.com/chrome/answer/9658361) |
|---|---|---|---|---|
| Open source | Yes, Apache 2.0 | Yes, GPL 3.0 | No | - |
| Price | Free | Free on GitHub and IzzyOnDroid; Plus version on Google Play is paid | Free, with one-time purchases for Premium features | Free |
| Separate data per app | Yes. Cookies only on Android 8 to 12 with System WebView | Yes, optional sandbox | Yes, sandboxes (Premium, Android 9+) | - |
| Ad blocking | Small built-in list | Filter lists you choose | On by default, lists update automatically, own lists with Premium | - |
| Lock per app | Password or biometric | Biometric or screen lock | - | - |
| Tor | Yes, with GeckoView | - | - | - |
| Engine | System WebView or GeckoView | System WebView | System WebView | Chrome |

A dash means that we found no clear statement, not that the feature is missing.

**Choose something else if** you want ad blocking with your own filter lists or camera and location access (Native Alpha), user scripts, printing and feed notifications (Hermit), or just a quick link to a site you trust (your browser).

## Install

Get the APK from [GitHub Releases](https://github.com/smellouk/shellify/releases/latest), or use the Obtainium button at the top to receive updates too.

### Signing Certificate Fingerprints

Use these to verify the APK signature.

```
SHA-256: EF:A3:C6:37:40:77:87:EE:97:18:58:7C:DE:FE:3F:86:02:E2:41:05:49:BE:DE:71:8F:4E:4D:74:EB:0C:23:21
SHA-1: 75:F2:73:AF:01:93:EF:08:F3:F2:2F:8C:B2:EA:FE:8B:BC:A0:27:73
```

## Privacy

Shellify is local-first. No account, no cloud sync, no analytics, no crash reporting. The app only connects to:

| When | Where |
|---|---|
| You open a web app | The website, and whatever it loads |
| You add a web app | The website, for its name, icon and color; `www.google.com/s2/favicons` as a fallback for the icon (never for Tor apps or `.onion` sites) |
| You download the brand icons or pick one | `cdn.jsdelivr.net` |
| You install GeckoView, or open the settings while it is installed (version check) | `maven.mozilla.org` |
| Translation is on for an app | `translate.googleapis.com` |
| You use a Tor app | The Tor network |
| You turn on Safe Browsing for GeckoView (off by default) | The Safe Browsing service GeckoView is set up with |

Your data stays on the phone, in a database encrypted with SQLCipher (AES-256).

Full details: [`docs/legal/privacy.md`](docs/legal/privacy.md)

## Contributing and help

Found a bug or missing a feature? [Open an issue](https://github.com/smellouk/shellify/issues). Pull requests are welcome, see [`CONTRIBUTING.md`](CONTRIBUTING.md). For security problems see [`SECURITY.md`](SECURITY.md).

---

# For developers

## Requirements

| Tool | Version |
|---|---|
| Android Studio | Ladybug or newer |
| JDK | 21 |
| Gradle | wrapper included |
| Android SDK | Compile SDK 36, Min SDK 26 |

Minimum device: **Android 8.0 (API 26)**
Target: **Android 16 (API 36)**

## Getting Started

```bash
# Clone
git clone https://github.com/smellouk/shellify.git
cd shellify

# Build debug APK
./gradlew assembleDebug

# Install on connected device
./gradlew installDebug

# Build release APK (requires signing config)
./gradlew assembleRelease
```

The project uses **convention plugins** defined in `build-logic/`. No manual SDK path configuration is required beyond a standard Android Studio setup.

## Architecture

Shellify follows **Clean Architecture** with strict layer separation enforced by Konsist at compile time.

```mermaid
graph TB
    subgraph Presentation["Presentation: feature:*"]
        screens["Compose Screens · ViewModels"]
    end
    subgraph Infrastructure["Infrastructure: core:*"]
        infra["database · engine · security · backup · crypto\nisolation · pwa · translate · theme · locale\niconpack · shortcut · deeplink · ui"]
    end
    subgraph Domain["Domain: core:domain  ·  Pure Kotlin, no Android deps"]
        domain["Models · Repository Interfaces · Use Cases"]
    end

    Presentation --> Infrastructure
    Presentation --> Domain
    Infrastructure --> Domain
```

- **`core:domain`**: Pure Kotlin (no Android dependency). Defines all models, repository interfaces, and use cases.
- **`core:*`**: Infrastructure modules that implement domain interfaces (database, engine, security, backup, etc.).
- **`feature:*`**: Presentation layer only. Each feature module contains screens and ViewModels; no direct data access.
- **`core:ui`**: Shared design system: composables, typography, spacing tokens, Material 3 theme.

Dependency direction: `feature:* → core:* → core:domain`. Feature modules never depend on each other or on `core:database`.

## Navigation

Navigation uses **Jetpack Compose Navigation**. All routes are defined in `Screen.kt`; the graph is assembled in `AppNavigation.kt`.

**Start destination logic:**

```
consent not given           →  ConsentScreen
onboarding not done         →  OnboardingScreen
whatsNewVersion outdated    →  WhatsNewScreen
otherwise                   →  HomeScreen
```

Bottom navigation (Home, Categories, Shortcuts, Settings) is only visible on top-level routes.

## Deep Linking

Two URI schemes are registered for importing app configurations:

| Scheme | Example |
|---|---|
| Custom | `shellify://add?url=<base64url-encoded-https-url>&name=<app-name>` |
| HTTPS | `https://shellify.app/add?url=<base64url-encoded-https-url>&name=<app-name>` |

The URL parameter must be **Base64url-encoded** (no padding) and must decode to an `https://` URL: HTTP is rejected.

A confirmation dialog showing the destination host is displayed before any app is added.

**Test with ADB:**

```bash
# Encode a URL
ENCODED=$(printf '%s' "https://youtube.com" | base64 | tr '+/' '-_' | tr -d '=')

# Fire the deep link
adb shell am start -a android.intent.action.VIEW \
  -d "shellify://add?url=${ENCODED}&name=YouTube" \
  io.shellify.app
```

## Backup format

A `.pwab` file is a ZIP archive that is encrypted as a whole.

- **Encryption:** PBKDF2-HMAC-SHA256 (100,000 iterations, random salt) and AES-256-GCM
- **Contents:** database dump, icons, settings including the hash of the app password, cookies, WebView profiles (Android 13+)
- **Not included:** the database passphrase, which each device creates itself
- **Storage:** user-selected folder via Android Storage Access Framework (SAF)
- **Schedule:** manual, weekly, or monthly via WorkManager
- **Cross-device:** restore on any device using the same password

Details: [`core/backup/README.md`](core/backup/README.md)

## Testing

```bash
# Unit tests: includes Konsist architecture checks
./gradlew testDebugUnitTest

# Screenshot regression tests
./gradlew verifyRoborazziDebug

# Instrumented tests (requires connected device or emulator)
./gradlew :app:connectedDebugAndroidTest

# Full local check suite
./gradlew detekt lintDebug testDebugUnitTest
```

| Layer | Framework |
|---|---|
| Unit tests | JUnit 4 + MockK |
| Compose UI tests | Compose UI Test (JUnit4 rule) |
| Screenshot tests | Roborazzi (Robolectric runner): golden images committed alongside UI changes |
| Architecture tests | Konsist: enforces Clean Architecture layer boundaries |
| Database tests | Room in-memory database |

Instrumented smoke tests cover navigation, consent gate, deep-link dialogs, and key screens end-to-end.

### Developer Tools

`docs/tools.html` is a single-page in-app test harness for manual feature testing. Serve it locally and load it inside Shellify:

```bash
# Tunnel host port 8080 to the device
adb reverse tcp:8080 tcp:8080

# Serve the docs folder (Python)
python3 -m http.server 8080 --directory docs
```

Then open `http://localhost:8080/tools.html` as a Shellify web app. Available tabs:

| Tab | What it tests |
|---|---|
| **Notifications** | `ShellifyBridge` dispatch, rate limit and truncation (System WebView), Web `Notification` permission flow and 10-second background timer (GeckoView) |
| **Popups** | `window.open()` / `target="_blank"` overlays, self-closing popups, and the OAuth `postMessage` round-trip |
| **Downloads** | Same-origin files, page-made files (`blob:`, `data:`), new-window downloads and a failing one, saved to the Downloads folder |
| **Files** | `<input type="file">` picker: single, multiple, `accept` filters, cancel-then-retry, and from a popup window |
| **Passkeys** | Passkey support check, registration and sign-in through the system prompt |
| **Scrolling** | Inner scroll container, iframe and touch-drag fixtures with a page-load counter: scrolling must never trigger pull-to-refresh; a message field checks the keyboard inset |
| **Page State** | Text, counter and page ID that must survive fold/unfold, rotation, split screen, resizing and dark mode; shows the live viewport and colour scheme |
| **Cookie Sharing** | Per-category shared-space storage: writes a tagged cookie + localStorage + IndexedDB marker in one app, then verifies another app in the same shared category sees it (renders a **SHARED ✓ / NOT SHARED ✗** verdict) |
| **Links** | Address changes without a page load (`pushState`, `replaceState`, hash) for Share / Copy link, and samples that Open link must accept or refuse |
| **User Agent** | `navigator.userAgent`, platform and client hints as the page sees them, in the page, an iframe and a popup |

## Code Quality

| Tool | Purpose |
|---|---|
| **Detekt** | Static analysis + ktlint formatting; config in `config/detekt/detekt.yml` |
| **Android Lint** | Resource, accessibility, and API-level checks; config in `config/lint/lint.xml` |
| **Konsist** | Architecture consistency: fails the build if layer rules are violated |

```bash
# Run Detekt
./gradlew detekt

# Run Lint
./gradlew lintDebug
```

## Tech Stack

| Component | Library |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material 3 |
| Navigation | Navigation Compose |
| Database | Room + SQLCipher |
| Preferences | DataStore |
| Networking | OkHttp |
| Image loading | Coil (+ SVG) |
| Browser engine | System WebView + GeckoView (optional) |
| Tor | Guardian Project `tor-android` + `jtorctl` |
| QR codes | ZXing Core |
| Biometrics | AndroidX Biometric |
| Background work | WorkManager |
| DI | Manual (ViewModel factories, no framework) |
| Build | AGP + KSP |

## Store listing

Texts and images for app stores that read the repository live in [`fastlane/`](fastlane/README.md).

## Roadmap

See [`.planning/ROADMAP.md`](.planning/ROADMAP.md) for the full phase breakdown. Active milestone: **v2, Privacy-First Feature Parity**.

## Localization

Three languages are supported at runtime, switchable from the onboarding screen or settings:

| Code | Language |
|---|---|
| `en` | English (default) |
| `fr` | French |
| `ar` | Arabic |

English is in `values/strings.xml`, with `values-fr/` and `values-ar/` next to it, in three modules: `core/ui` (most texts), `app` and `feature/add`.

---

## Legal

- **Terms of Service:** [`docs/legal/terms.md`](docs/legal/terms.md)
- **Privacy Policy:** [`docs/legal/privacy.md`](docs/legal/privacy.md)
- **Branding:** The "Shellify" name, logo, and project branding are identifiers of the official project and are not granted under the open-source license. See [`NOTICE`](NOTICE).

---

## Contact

[contact@shellify.app](mailto:contact@shellify.app)
