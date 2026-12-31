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

**Signing certificate fingerprints**, to verify the APK signature:

```
SHA-256: EF:A3:C6:37:40:77:87:EE:97:18:58:7C:DE:FE:3F:86:02:E2:41:05:49:BE:DE:71:8F:4E:4D:74:EB:0C:23:21
SHA-1: 75:F2:73:AF:01:93:EF:08:F3:F2:2F:8C:B2:EA:FE:8B:BC:A0:27:73
```

---

You want Reddit, Discord or Mastodon on your phone, but not their apps. Shellify puts the website on your home screen as an app instead. Each one keeps its own logins, away from your browser and from your other web apps. You can block common ads, ask for a fingerprint before it opens, or send it through Tor.

No account, no cloud, no analytics. Free and open source, for Android 8.0 and later.

<p align="center">
  <img src="docs/demo.gif" alt="Adding a website to Shellify and opening it from the home screen" width="240">
</p>

## Get started

1. Install Shellify from [GitHub](https://github.com/smellouk/shellify/releases/latest), or with Obtainium to receive updates too.
2. Tap **+** and enter the address of a website. Shellify looks up its name, icon and color.
3. Choose what you need: ad blocking, lock, incognito, Tor and more.
4. Add it to your home screen and open it like any other app.

### Which file to download

Each release has one APK per processor type, about half the size of the universal one. Obtainium chooses the right file for you.

| File | For | Size |
|---|---|---|
| `app-arm64-v8a-release.apk` | Nearly every phone of the last years | about 30 MB |
| `app-universal-release.apk` | Every phone. Take this one if you are not sure | about 60 MB |
| `app-armeabi-v7a-release.apk` | Older 32-bit phones | about 30 MB |
| `app-x86_64-release.apk`, `app-x86-release.apk` | Emulators and some Chromebooks | about 30 MB |

You can switch between these files later: install the other one over it, and your data stays.

## Features

### Keep it private

- **Separate logins**: every web app has its own cookies, so you can use the same site with two accounts
- **Shared sign-in**: or let the apps of one category share their logins
- **Ad and tracker blocking**, on or off per app
- **Always incognito**: forget the site's data when the app is closed
- **Tor**: send a web app through Tor, `.onion` sites included
- **Proxy**: send a web app through your own SOCKS5 or HTTP proxy
- **Network log**: see which addresses a web app contacted

### Keep it safe

- **App lock**: password, fingerprint or face, chosen per app
- **Passkeys** with [a password manager that accepts Shellify](#passkeys)
- **Client certificates (mTLS)**: choose one that is installed in Android when a site asks for it. With GeckoView, a site that names the certificate authorities it accepts cannot ask; use System WebView for such a site
- **HTTPS by default**: plain HTTP is refused, except on localhost and `.onion` sites. You can allow it for a single app, for example for a device in your home network
- **Screenshot protection**: optional, also hides Shellify in the recent apps screen
- **Emergency wipe**: delete all web apps and their data at once

### Everyday use

- **Home-screen shortcuts** with the site's icon, a brand icon or your own image
- **Notifications** per app, with quiet hours and a history
- **Background audio** per app: music, radio and podcasts go on with the screen off, with buttons in the notification. Off by default
- **Picture-in-picture**: switch it on for an app, leave it while a video plays in full screen, and it goes on in a small window. Never for locked, incognito or Tor apps
- **Downloads with a progress notification, and file uploads**
- **Links**: share, copy or open one, continue a page in your browser, or send a link from another app to the matching web app
- **Find in page** with the number of matches
- **Text size and dark mode** per app: make the text of a site larger or smaller, and darken sites that have no dark theme
- **Reading mode, fullscreen and pull to refresh**
- **Translation** into 18 languages with Google Translate. Off by default, because the text of the page is sent to Google
- **User agent** per app: the browser engine's own (default), Chrome mobile, Chrome desktop or Safari

### Make it yours

- **Two engines**: Android System WebView, or Mozilla GeckoView as an optional download
- **Encrypted backup**: your apps, settings and website sign-ins in one file, protected with your password, made by hand, weekly or monthly
- **Repair screen**: when Shellify keeps crashing, it finds the cause and can save your apps, clear the damaged data and restore them
- **Share a web app** as a link or QR code, or share the plain website address
- **Categories, search and themes** (light, dark, Material You)
- **English, French and Arabic**

## Good to know

- **Ad blocking is basic.** System WebView uses a small built-in list, GeckoView uses Mozilla's tracking protection. For GeckoView apps you can add uBlock Origin in the settings, except for incognito apps and apps with Tor or a proxy. Ads that a site serves itself, such as sponsored posts in a feed, are not blocked.
- **No camera, microphone or location** for websites, so voice and video calls don't work.
- **Isolation depends on your phone.** On Android 8 to 12 with System WebView, only cookies are separate. On Android 13 or later, or with GeckoView, storage and cache are separate too.
- **Tor needs GeckoView.** Once you open a Tor app, all GeckoView apps use Tor until Shellify is closed completely. Videos that a site gives as an HLS address (`.m3u8`) without its own player do not play in them. Tor hides your IP address, not who you are on a site where you sign in.
- **A proxy needs GeckoView**, which can log in to an HTTP proxy, but not to a SOCKS5 proxy. All open GeckoView apps share one connection, so Shellify restarts when you switch between apps with different ones. As with Tor, HLS videos without a player of the site do not play, and sites cannot read text aloud.
- **Background notifications need GeckoView** and a permanent notification.
- **Background audio follows the sound of audio and video players**, for one web app at a time. Sounds shorter than 3 seconds, and sound that a page makes without a player, as many games do, are left out. With System WebView it needs version 88 or later.
- **Clearing data after 3 wrong passwords** is optional, and also removes the lock of that app.

## Privacy

Shellify is local-first. No account, no cloud sync, no analytics, no crash reporting. The app only connects to:

| When | Where |
|---|---|
| You open a web app | The website, and whatever it loads |
| You add a web app | The website, for its name, icon and color; `www.google.com/s2/favicons` as a fallback for the icon (never for `.onion` sites or saved apps with Tor or a proxy) |
| You download the brand icons or pick one | `cdn.jsdelivr.net` |
| You install GeckoView | `maven.mozilla.org` |
| You use a GeckoView app: tracker lists and engine settings | `shavar.services.mozilla.com`, `*.cdn.mozilla.net`, `firefox.settings.services.mozilla.com`, `detectportal.firefox.com` |
| You choose an ad blocker add-on for GeckoView apps, or check it for an update | `addons.mozilla.org`, `versioncheck.addons.mozilla.org` |
| An ad blocker add-on is in use: its filter lists | Servers of the add-on's project and of the list authors |
| Translation is on for an app | `translate.googleapis.com` |
| You use a Tor app | The Tor network |
| You use an app with a proxy | Your proxy, which connects to the website |
| You turn on Safe Browsing for GeckoView (off by default) | The Safe Browsing service GeckoView is set up with |

Your data stays on the phone, in a database encrypted with SQLCipher (AES-256).

Full details: [`docs/legal/privacy.md`](docs/legal/privacy.md)

## Passkeys

Websites can ask for a passkey. You need Android 14 or later, and a password manager that accepts Shellify. Each password manager decides that itself:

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
| Ad blocking | Small built-in list; uBlock Origin as an optional add-on with GeckoView | Filter lists you choose | On by default, lists update automatically, own lists with Premium | - |
| Lock per app | Password or biometric | Biometric or screen lock | - | - |
| Tor | Yes, with GeckoView | - | - | - |
| Engine | System WebView or GeckoView | System WebView | System WebView | Chrome |

A dash means that we found no clear statement, not that the feature is missing.

**Choose something else if** you want ad blocking with your own filter lists or camera and location access (Native Alpha), user scripts, printing and feed notifications (Hermit), or just a quick link to a site you trust (your browser).

## Help and contact

Found a bug or missing a feature? [Open an issue](https://github.com/smellouk/shellify/issues), or write to [contact@shellify.app](mailto:contact@shellify.app). For security problems see [`SECURITY.md`](SECURITY.md).

## Legal

- **Terms of Service:** [`docs/legal/terms.md`](docs/legal/terms.md)
- **Privacy Policy:** [`docs/legal/privacy.md`](docs/legal/privacy.md)
- **Branding:** The "Shellify" name, logo, and project branding are identifiers of the official project and are not granted under the open-source license. See [`NOTICE`](NOTICE).

---

## For developers

Pull requests are welcome, see [`CONTRIBUTING.md`](CONTRIBUTING.md).

### Requirements

| Tool | Version |
|---|---|
| Android Studio | Ladybug or newer |
| JDK | 21 |
| Gradle | wrapper included |
| Android SDK | Compile SDK 36, Min SDK 26 |

Minimum device: **Android 8.0 (API 26)**
Target: **Android 16 (API 36)**

### Build and install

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

# Same, plus a smaller APK for each processor type
./gradlew assembleRelease -Pshellify.apkPerAbi
```

The project uses **convention plugins** defined in `build-logic/`. No manual SDK path configuration is required beyond a standard Android Studio setup.

### Architecture

Shellify follows **Clean Architecture** with strict layer separation enforced by Konsist at compile time.

```mermaid
graph TB
    subgraph Presentation["Presentation: feature:*"]
        screens["Compose Screens · ViewModels"]
    end
    subgraph Infrastructure["Infrastructure: core:*"]
        infra["database · engine · security · backup · crypto\nisolation · pwa · translate · theme · locale\niconpack · shortcut · deeplink · recovery · ui"]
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

### Tech Stack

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

### Testing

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

#### Developer Tools

`docs/tools.html` is a single-page in-app test harness for manual feature testing. Serve it locally and load it inside Shellify:

```bash
# Tunnel host port 8080 to the device
adb reverse tcp:8080 tcp:8080

# Serve the docs folder (Python)
python3 -m http.server 8080 --directory docs
```

Then open `http://localhost:8080/tools.html` as a Shellify web app. Pick a tool from the list at the top:

| Tool | What it tests |
|---|---|
| **Notifications** | `ShellifyBridge` dispatch, rate limit and truncation (System WebView), Web `Notification` permission flow and 10-second background timer (GeckoView) |
| **Popups** | `window.open()` / `target="_blank"` overlays, self-closing popups, the OAuth `postMessage` round-trip, and what a page asks the app to show: lists, messages, date, time and color pickers |
| **Downloads** | Same-origin files, page-made files (`blob:`, `data:`), new-window downloads and a failing one, saved to the Downloads folder |
| **Files** | `<input type="file">` picker: single, multiple, `accept` filters, cancel-then-retry, and from a popup window |
| **Passkeys** | Passkey support check, registration and sign-in through the system prompt |
| **Client Certificate** | Install steps for a public test certificate, two test servers to add as apps, what to check on each engine, and a quick check in the page (System WebView) |
| **Scrolling** | Inner scroll container, iframe and touch-drag fixtures with a page-load counter: scrolling must never trigger pull-to-refresh; a message field checks the keyboard inset |
| **Page State** | Text, counter and page ID that must survive fold/unfold, rotation, split screen, resizing and dark mode; shows the live viewport and colour scheme |
| **Cookie Sharing** | Per-category shared-space storage: writes a tagged cookie + localStorage + IndexedDB marker in one app, then verifies another app in the same shared category sees it (renders a **SHARED ✓ / NOT SHARED ✗** verdict) |
| **Links** | Address changes without a page load (`pushState`, `replaceState`, hash) for Share / Copy link, and samples that Open link must accept or refuse |
| **User Agent** | `navigator.userAgent`, platform and client hints as the page sees them, in the page, an iframe and a popup |
| **Leak Check** | Whether the app can reveal the real IP address behind Tor or a proxy: the address websites see, IPv4 and IPv6 alone, WebRTC, and GeckoView's built-in HLS player. Contacts Cloudflare servers, only after a tap |
| **Audio & Video** | Background audio: whether sound goes on with the screen off or another app open, with a two-track music player with Media Session actions, a YouTube video, a Web Audio tone and a timed test. Picture-in-picture: full screen and the small window over other apps, with a wide and a tall video, muted video and full screen without a video. A result for each part and one log. Contacts YouTube, only after a tap |
| **Display** | The text size and page theme of an app: measures the text against the size set in the app, shows which theme the app asks for and whether it changes without a reload, and opens a light page (`docs/tools-light.html`) to see how pages without a dark theme are darkened |

### Code Quality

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

### Navigation

Navigation uses **Jetpack Compose Navigation**. All routes are defined in `Screen.kt`; the graph is assembled in `AppNavigation.kt`.

**Start destination logic:**

```
consent not given           →  ConsentScreen
onboarding not done         →  OnboardingScreen
whatsNewVersion outdated    →  WhatsNewScreen
otherwise                   →  HomeScreen
```

Bottom navigation (Home, Categories, Shortcuts, Settings) is only visible on top-level routes.

### Deep Linking

Two URI schemes are registered for importing app configurations:

| Scheme | Example |
|---|---|
| Custom | `shellify://add?url=<base64url-encoded-url>&name=<app-name>` |
| HTTPS | `https://shellify.app/add?url=<base64url-encoded-url>&name=<app-name>` |

The URL parameter must be **Base64url-encoded** (no padding) and must decode to an `https://` or `http://` URL. An `http://` address can only be saved after the user turns on **Allow HTTP** in the form.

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

### Backup format

A `.pwab` file is an encrypted ZIP archive.

- **Encryption:** PBKDF2-HMAC-SHA256 (100,000 iterations, random salt) and AES-256-GCM
- **Contents:** database dump, icons, settings including the hash of the app password, cookies and stored data of the websites from both engines
- **Not included:** the database passphrase, which each device creates itself
- **Storage:** user-selected folder via Android Storage Access Framework (SAF)
- **Schedule:** manual, weekly, or monthly via WorkManager
- **Cross-device:** restore on any device using the same password

Details: [`core/backup/README.md`](core/backup/README.md)

### Localization

Three languages are supported at runtime, switchable from the onboarding screen or settings:

| Code | Language |
|---|---|
| `en` | English (default) |
| `fr` | French |
| `ar` | Arabic |

English is in `values/strings.xml`, with `values-fr/` and `values-ar/` next to it, in four modules: `core/ui` (most texts), `app`, `feature/add` and `feature/recovery`.

### Store listing

Texts and images for app stores that read the repository live in [`fastlane/`](fastlane/README.md).

### Roadmap

See [`.planning/ROADMAP.md`](.planning/ROADMAP.md) for the list for the next release and the full phase breakdown.
