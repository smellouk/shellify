# `core:engine`

> Browser engine abstraction layer supporting System WebView and Mozilla GeckoView, with Tor via Guardian Project tor-android and a proxy per app

## Overview

`core:engine` provides a unified interface for embedding web content in Shellify. It abstracts over two distinct browser backends (Android's built-in System WebView and Mozilla GeckoView) so the rest of the app remains agnostic to the underlying rendering engine. GeckoView is downloaded and installed at runtime (not bundled) to keep the base APK lightweight.

- Namespace: `io.shellify.core.engine`
- Convention plugin: `shellify.android.library`

## Purpose

- Decouple feature modules from specific browser engine APIs
- Enable optional GeckoView adoption without touching feature code
- Provide ad-blocking at the network request level, before content is rendered
- Support user-agent overrides for full PWA compatibility: the host resolves the global default and the per-app override and calls `BrowserEngine.setUserAgent` before the first load

## Key Classes / Files

| Class | Description |
|---|---|
| `BrowserEngine` | Interface implemented by both engine backends. Declares `loadUrl()`, `goBack()`, `goForward()`, `reload()`, and engine lifecycle methods. |
| `BrowserEngineCallback` | Callback interface for page load progress, network errors, DOM change events, and network request interception (`onRequestIntercepted(url, blocked)`). |
| `GeckoViewEngine` | `BrowserEngine` implementation backed by Mozilla GeckoView. `reload()` loads the requested address again while no page has been shown yet. |
| `SystemWebViewEngine` | `BrowserEngine` implementation backed by `android.webkit.WebView`. |
| `WebViewPageFinder` / `GeckoPageFinder` | Find in page for each engine, behind `BrowserEngine.findInPage()`, `findNext()` and `clearFind()`. |
| `PullToRefreshGate` | Decides per touch gesture whether pull-to-refresh may start. The gesture belongs to the page until the engine reports that nothing under the finger could scroll up. |
| `PullAwareWebView` / `PullAwareGeckoView` | Engine views that feed the gate: Chromium's leftover overscroll (`overScrollBy`) and GeckoView's `InputResultDetail`. Exposed to the host through `BrowserEngine.canScrollUp()`. |
| `FontScaledWebView` | Base of the page and popup WebViews. Applies a system font size change to a live page; WebView itself reads the font scale only on creation. |
| `ResizedGeckoView` | GeckoView that drops the library's own keyboard listener. The host already shrinks the view for the keyboard; counting it twice hides bottom-pinned content. |
| `DownloadRequest` / `DownloadContent` | A download a page asked for, the same for both engines: a safe file name, a type, and where its bytes come from. |
| `PublicDownloadStore` | Writes a `DownloadRequest` to the public Downloads folder and removes the file again if the download fails. |
| `GeckoEngineManager` | Downloads GeckoView (version in `GECKO_VERSION`) from `maven.mozilla.org`; detects the ABI the app runs as (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`); SHA-256 verifies the downloaded AAR; extracts native `.so` libraries to `filesDir/gecko_engine/lib/$abi/`; exposes a `StateFlow<GeckoInstallState>` for UI observation. |
| `GeckoLibraries` | The ABI this process runs as, and the order in which the GeckoView libraries are loaded. |
| `GeckoInstallCheck` | Tells whether an installed GeckoView is complete and of the version the app was built for. Loads nothing. |
| `ChromeUserAgent.kt` | What a System WebView sends for each `UserAgentMode`, and `installedChromeVersion()` for the rest of the app. See [User agent](#user-agent). |
| `WebViewManager` | Applies Shellify's settings to a `WebView`: JavaScript, storage, user agent, popups, cookies, no mixed content, passkeys. |
| `FileChooserRequest` | One `<input type="file">` request, engine-neutral: MIME types, single/multiple, and `resolve(uris)` / `cancel()`, which answer the engine exactly once. |
| `GeckoFilePromptDelegate` | GeckoView `PromptDelegate` for file prompts. The one the engine uses: it extends `GeckoPagePromptDelegate`. |
| `PagePrompt` / `GeckoPagePromptDelegate` | What a page asks the app to show: lists, messages, dates, times and colors. See *Page prompts (GeckoView)*. |
| `ClientCertificateManager` | Answers the sites that ask for a client certificate, for both engines. See *Client certificates (mTLS)*. |
| `WebViewCertificateGuard` | Keeps WebView's process-wide client certificate list to one app at a time. |
| `GeckoCertificatePromptDelegate` | GeckoView `PromptDelegate` for certificate requests. `GeckoPagePromptDelegate` extends it. |
| `PasskeySupport` | Turns WebAuthn on for each engine only where Android's Credential Manager can answer. |
| `PageAudio` / `AudioCommand` | What a page plays, and what can be asked of it, the same for both engines. See *Background audio*. |
| `FullScreenVideo` | The video that fills the screen: size and whether it plays, the same for both engines. See *Full screen video*. |
| `PlainHttpGuard` | Keeps one engine from opening plain HTTP pages, unless its app allows it. See *Plain HTTP*. |
| `UploadCopyStore` | Private, temporary copies of picked files for GeckoView (`cacheDir/webview_uploads/`). |
| `AdBlocker` | Blocks sub-resources in the System WebView engine. `shouldBlock(request, trackerBlockingEnabled)` returns an empty response for a blocked address, or null. Never blocks the main page. |
| `AdBlockFilterCache` | The rules, in memory: a small built-in set of ad hosts and address patterns, plus the tracker hosts from `assets/easyprivacy_domains.txt`. Nothing is downloaded or saved. |
| `AdBlockAddon` | The ad blocker add-ons a user can choose for GeckoView, and what each may ask for. |
| `AdBlockAddonManager` / `AdBlockAddonStore` | When the chosen add-on runs, and how Gecko installs it. |

### GeckoInstallState

```
NotInstalled → Downloading → Installing → Installed(verified)
                                        ↘ Error
```

All native libraries of GeckoView are left out of the APK (`packaging { jniLibs }` in `app/build.gradle.kts`). They come with the download and are loaded from there. `GeckoLibraries` keeps the load order: the linker does not search the download folder, so each library must be loaded after the ones it needs. At startup `GeckoNativeLoader` loads them only when the installed version is `GECKO_VERSION`: a loaded library stays in memory until the process ends, so an old one would make a newly installed version crash. When GeckoView is updated, compare the exclusion list and the load order with the new AAR.

The app only accepts `GECKO_VERSION`, because its Kotlin code is compiled against that version. It never offers a newer one: a GeckoView update always comes with an app update.

## User agent

Websites such as YouTube compare the user agent with the real engine and stop working when they differ, so no Chrome version is written into the code.

| `UserAgentMode` | System WebView | GeckoView |
|---|---|---|
| `DEFAULT` | Chrome (mobile) in the version of the WebView. Never the raw one: its `; wv` marker stops the Google sign-in, and it names the device. If the WebView names no Chrome version, its own user agent stays. | Gecko's own |
| `CHROME_MOBILE`, `CHROME_DESKTOP` | Chrome in the version of the WebView | Chrome in the version of the installed WebView. The engine is still Gecko, so a website may refuse it. |
| `SAFARI_MOBILE` | Fixed | Fixed |

The client hints (`Sec-CH-UA`) are left to the WebView.

## Dependencies

```kotlin
// core/engine/build.gradle.kts
dependencies {
    implementation(project(":core:domain"))
    implementation(libs.androidx.webkit)
    implementation(libs.geckoview)
    implementation(libs.okhttp)
    implementation(libs.tor.android)
    implementation(libs.jtorctl)
}
```

## Usage

**Engine selection (feature:settings toggle):**

```kotlin
val engine: BrowserEngine = if (geckoInstalled) {
    GeckoViewEngine(context, callback)
} else {
    SystemWebViewEngine(context, callback)
}
```

**Observing GeckoView install state:**

```kotlin
geckoEngineManager.installState.collect { state ->
    when (state) {
        is GeckoInstallState.Downloading -> showProgress(state.progress)
        is GeckoInstallState.Installed   -> enableGeckoOption()
        is GeckoInstallState.Error       -> showError(state.message)
        else -> Unit
    }
}
```

**Ad-block check (called from WebViewClient.shouldInterceptRequest):**

```kotlin
adBlocker.shouldBlock(request, app.trackerBlockingEnabled)?.let { return it }
```

## Mermaid Diagram

```mermaid
stateDiagram-v2
    [*] --> NotInstalled

    NotInstalled --> Downloading : user enables GeckoView
    Downloading --> Installing : AAR downloaded & SHA-256 verified
    Installing --> Installed : .so libs extracted to filesDir
    Downloading --> Error : network failure or hash mismatch
    Installing --> Error : extraction failed
    Error --> Downloading : user retries
    Installed --> [*]
```

## Configuration

| Item | Value / Location |
|---|---|
| GeckoView version | `geckoview` in `gradle/libs.versions.toml`; keep `GECKO_VERSION` in `GeckoEngineManager` the same |
| Maven repository | `https://maven.mozilla.org/maven2` |
| Native lib output path | `filesDir/gecko_engine/lib/$abi/` |
| ABI list | `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86` |
| Ad rules | Built into `AdBlockFilterCache`; changed only by an app update |
| Tracker hosts | Bundled in `assets/easyprivacy_domains.txt` |
| Native libs in APK | All GeckoView libraries are excluded via `packaging { jniLibs { excludes } }`; the Tor library is included |

**Consumers:** `app` (GeckoEngineManager init on startup), `feature:webview` (engine selection + routing), `feature:settings` (engine toggle + Tor toggle), `feature:add` (site preview).

## Popup Windows (OAuth / "Sign in with Google")

OAuth and SSO flows open their consent screen in a popup via `window.open()` / `target="_blank"`. Both engines surface popups as real, interactive windows instead of dropping them:

- **System WebView**: `WebViewManager` enables `setSupportMultipleWindows(true)`; `SystemWebViewEngine` overrides `WebChromeClient.onCreateWindow` to spawn a popup `WebView` and `onCloseWindow` to dismiss it. The popup must share the parent's per-app WebView profile (applied by the host in `onShowPopup`) so cookies set during sign-in reach the opener.
- **GeckoView**: `GeckoViewEngine.onNewSession` returns a new **unopened** child `GeckoSession` built from the parent's settings (per the GeckoView contract; GeckoView opens it). The child inherits the parent `contextId`, so cookies/storage are shared automatically. `ContentDelegate.onCloseRequest` dismisses the popup.

The engine creates the popup view and asks the host to display it via `BrowserEngineCallback.onShowPopup(view)` / `onClosePopup(view)`. `BrowserEngine.closeTopPopup()` lets the host (e.g. back-press) dismiss the topmost popup, tearing down its session. Popups are also destroyed with the engine. The shared `isExternalScheme(url)` guard keeps http(s) navigation (including `accounts.google.com` redirects) inside the popup and hands non-http schemes to the host.

## Find in page

`BrowserEngine.findInPage()` searches the open page and highlights every match. `FindInPageResult` says which match is selected, counted from 1, and how many there are.

- **System WebView** reports numbers that still grow while it counts. Only the final ones are passed on.
- **GeckoView** stops counting at 1000 matches and then gives no total. The result says `hasMore`. The highlighting is switched on after each search, because a page forgets the setting when it was made before its first one.

## File Uploads (`<input type="file">`)

Both engines turn a page's file request into a `FileChooserRequest` and hand it to `BrowserEngineCallback.onShowFileChooser`. The host shows the picker and answers with `resolve(uris)` or `cancel()`. The default implementation cancels, so a host without UI never leaves the page waiting. Popup windows use the same path.

- **System WebView**: `WebChromeClient.onShowFileChooser`. The page receives the picked `content://` URIs directly. This works with `allowContentAccess = false`, which only stops *pages* from loading `content://` URLs, so that setting stays off.
- **GeckoView**: `PromptDelegate.onFilePrompt`. Gecko needs real file paths, so the picked files are copied to `cacheDir/webview_uploads/` first. Copies are deleted when the engine is destroyed; leftovers from a killed process are deleted at the next upload.

Not supported: camera capture (`capture`) and folder upload (`webkitdirectory`).

## Page prompts (GeckoView)

System WebView shows `<select>` lists, `alert()` and date pickers itself. GeckoView shows none of them: it asks the app, and a page whose question nobody answers behaves as if the user had cancelled.

`GeckoPagePromptDelegate` turns each question into a `PagePrompt` and hands it to `BrowserEngineCallback.onPagePrompt`. The host shows it and calls `answer(value)` or `dismiss()`; only the first call counts. The default implementation dismisses, so a host without UI never leaves the page waiting. Popup windows use the same path.

- `onPagePromptGone` takes a question back, for example when the page closed its list. The host only hides it.
- A page can change a list while it is open. Gecko then sends a new prompt: the old one is taken back and the new one shown.
- Questions of a session that closes or crashes, and all of them when the engine is destroyed, are taken back.
- Values of dates and times are written the way HTML does (`2026-03-09`, `2026-W11`, `14:05`). An empty answer clears the field.

## Client certificates (mTLS)

A server can ask for a client certificate. Both engines turn that into a `ClientCertificateRequest` and hand it to `BrowserEngineCallback.onClientCertificateRequested`; the default answers "no certificate". The host passes it to `ClientCertificateManager` (package `core/clientcert/`, one per process), together with the `ClientCertificateSession` of the open app. The manager uses, in this order: the answer given earlier in the session, the choice remembered for the app and the site, or Android's own chooser (`KeyChain`). Only the alias is stored. The private key stays in Android's key store.

| App | `ClientCertificatePolicy` |
|---|---|
| Normal | `REMEMBER`: asked once per site, the choice is stored |
| Always incognito, preview | `SESSION_ONLY`: asked again in every session, nothing is stored |
| Tor | `NEVER`: never sent, never asked. A certificate names its owner to the site |

- "None" or Back goes on without a certificate until the app is closed. It is not stored.
- The chooser opens only while the app is unlocked and in front. A request that comes earlier waits, also over an activity recreation.
- In the background (`ClientCertificateSession.inBackground`) only a remembered choice is used.
- If a remembered certificate was removed or its permission revoked, the user is asked again. The host reports a refused connection (`BrowserEngineCallback.onConnectionRefused`) to `onConnectionFailed`, and then the next attempt asks again too.
- **Both engines keep the last answer for the whole process**, so the manager tells them to forget it (`EngineCertificateMemory`) after a reset, when a session ends, and when another app comes to the front.
- **System WebView** keeps one list for all profiles. `WebViewCertificateGuard` gives the list to the app in front and clears it before another one may load. Requests of an app in the background to a site another app answered get an empty response. WebSockets and service workers do not pass through that check.
- **GeckoView** reports neither the port nor the key types, so a choice made there applies to the host on every port.
- **Not working with the GeckoView version used now (140): sites that name the certificate authorities they accept**, which nginx and Apache normally do. Gecko's own script (`ClientAuthDialogService.sys.mjs`) fails on the list before it asks, so the site gets no certificate and the user no question. Such a site needs System WebView. Check this again at the next GeckoView upgrade, for example with `https://client.badssl.com/`.
- **GeckoView 140 looks for new certificates at most every three seconds.** The first use of a certificate in a process therefore waits up to 3.3 seconds, or Gecko would ignore it and remember "none". "None" is answered with an empty alias, because a page whose prompt is dismissed never finishes loading.
- **Gecko opens no connections ahead of a request** (`network.http.speculative-parallel-limit` is 0). GeckoView 140 cannot ask on such a connection: the server got no certificate, and if it accepts that, the page loaded without one and without a question.
- `GeckoEngineManager.forgetClientCertificates()` clears the answers of all sites. Clearing one host leaves out those given in private mode, and `ClearFlags.SITE_SETTINGS` as a whole would delete the site's permissions, such as notifications.

## Clearing GeckoView data

`GeckoEngineManager.clearDataForContext(isolationId)` clears one app's (or shared space's) `contextId`. Only a running Gecko can do that, so the runtime is started when this process has not used it yet, unless Gecko never stored anything (`filesDir/mozilla` missing) or is not installed. Must be called on the main thread.

`alwaysIncognito` apps open in a private-mode `GeckoSession`: their data stays in memory and is gone with the session or the process.

## Downloads

Both engines turn a download into a `DownloadRequest` and pass it to `BrowserEngineCallback.onDownload(request)`. The host must either save it with `PublicDownloadStore` or call `discard()`, which is the default. The code is in `core/download/`.

- **GeckoView**: `onExternalResponse` already holds the response, also for `blob:` and `data:` links. `StreamContent` copies that stream and nothing is requested again, so Tor, cookies and one-time links behave as in the page.
- **System WebView**: a `DownloadListener` only gets the address, so the file is requested again. `HttpContent` sends the cookies of the web app's own profile (not the global cookie jar), its user agent and the referrer. It uses `HttpURLConnection`, follows redirects itself so each host gets only its own cookies, and adds no `OkHttpClient`. `BlobContent` reads `blob:` links through the page and `DataUrlContent` decodes `data:` links.
- **Tor**: System WebView has no download listener for Tor apps, because the second request would bypass Tor. Tor downloads work on GeckoView only.
- **Progress**: `PublicDownloadStore.save` reports the bytes written and `DownloadContent.expectedSize`. The size stays unknown when the server does not send it, or when Gecko unpacks a compressed response.
- **File names** come from the server or page and pass through `downloadFileName`, which removes folders and characters that are not allowed.
- **Storage**: `MediaStore` on Android 10 and later; the public folder with `WRITE_EXTERNAL_STORAGE` on Android 8 and 9.
- **Popups** that never showed a page are closed when their download starts or, on GeckoView, when their load fails.
- **Older System WebViews** without `DOCUMENT_START_SCRIPT` (seen on version 91) get the page script in `onPageStarted` instead. Without it, page-made files lose their name and a revoked `blob:` link can't be read. Files offered while the page is still loading, or inside an iframe, are not covered there.

Known limits on System WebView: files generated by a form post and one-time links can fail because of the second request, a server error on a `<a download>` link is not reported by WebView, and the name in the `download` attribute is ignored for normal links.

## Plain HTTP

Android can only allow plain HTTP for all of Shellify, so both engines check every address with `isPlainHttpBlocked` (`core:domain`). `applyAllowHttp(app)` takes over the setting of the app, also while a page is open.

- A blocked page is reported with `BrowserEngine.ERROR_HTTP_BLOCKED` and never replaces the page before it. Going back therefore only calls `onBlockedPageLeft()`: the host shows the old page, nothing loads.
- `reload()` tries the blocked page again. A popup that wants to open one is closed.
- Links, redirects, frames and downloads are checked too. An `http://` link is blocked even if the site would have sent the browser on to HTTPS.
- On an HTTPS page neither engine loads HTTP scripts or frames, with or without the setting.

What is not covered while the setting is off:

- GeckoView has no hook for images and scripts. An HTTP page that is allowed anyway (localhost, `.onion`) can load them over HTTP from other hosts; System WebView blocks that.
- System WebView reports a redirect after a sent form only when the page starts, so that request may already be on its way when the page is stopped.
- WebSockets (`ws://`) are not checked.
- After the setting is turned off, going back in GeckoView can still show an HTTP page that was opened before.

## Passkeys (WebAuthn)

Both engines send passkey requests to Android's Credential Manager (Android 14+), which shows the system prompt and the user's providers. The app manifest declares `CREDENTIAL_MANAGER_SET_ORIGIN` and `CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS`; without the first one, neither engine can pass the page's origin on.

- **System WebView**: off by default. `WebViewManager` calls `PasskeySupport.configure`, which selects `WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER`. `FOR_APP` is no use here: it only serves sites that list Shellify in their Digital Asset Links file. Passkey autofill (`mediation: "conditional"`) is not supported by WebView.
- **GeckoView**: on by default. `GeckoEngineManager` turns it off where Credential Manager is missing, because the Play services fallback only serves browsers allowlisted by Google and leaves a refused sign-in pending forever.
  **Known limit:** GeckoView 140 also takes that fallback when Credential Manager returns no passkey, for example because no provider has a matching one or Google refused Shellify. On an emulator with only Google Play services, the sign-in was still pending after 90 seconds. Registration ended with an error at once.

Each provider decides whether it trusts Shellify as a browser. Bitwarden asks the user once; Google Password Manager needs an approval from Google for the package name and signing certificate. Without it, registration fails at once with `NotReadableError`, and logcat shows `rejecting asserted origin` (confirmed on a Pixel with Android 17). The "use another device" option goes through the same check. The root README lists which password managers are expected to work and how to set up Bitwarden: keep that table current. Passkeys belong to the provider, not to a Shellify app: two isolated apps on the same site can use the same passkey.

## Notifications (GeckoView)

`GeckoNotificationDelegate` hands the notifications of all sites to one `BrowserEngineCallback`: `onNotificationReceived` for a new one or a replacement, `onNotificationClosed` when the site calls `close()`. It is set on the `GeckoRuntime`, so the engine or service that set it last gets everything.

Gecko 140 does not pass on the tag the site chose, but a hash of origin, context id and tag (or a random id). It is never empty, and the same value means the same notification. Gecko does not say whether the site set `renotify`, so every replacement alerts again. Closing or leaving the page closes no notifications.

## Text size and page theme

`applyDisplay(WebApp)` applies `textSizePercent` and `pageTheme`. Both change an open page at once, without a reload. The code is in the package `core/display/`.

| | System WebView (`WebViewDisplay`) | GeckoView (`GeckoDisplay`) |
|---|---|---|
| Text size | `textZoom`, on top of the font size of the phone | `fontSizeFactor`, with the font size of the phone multiplied in |
| Page asks for the theme | The context of the WebView says light or dark (`WebViewDisplay.wrap`) | `preferredColorScheme`, which belongs to the runtime. That is enough, because one app is in front at a time |
| Page without a dark theme | Chromium darkens it (`setAlgorithmicDarkeningAllowed`), only with **Dark** | `DarkPageScript` inverts it, only with **Dark** |

- **Auto** follows the phone and never changes the colors of a page.
- `DarkPageScript` measures how bright the page is, so a site with its own dark theme is left alone. Photos and videos keep their colors, SVG images are inverted with the text. It is off during full screen.
- It runs as a plain `javascript:` address and a constructed style sheet, because many sites forbid `eval()` and inline styles.
- **Known limits in GeckoView:** the text size is rounded to the steps of Gecko's page zoom, so it can be a few percent off, a frame of another site keeps its own colors, a background picture that comes from a style sheet is inverted, and a page can be light for a moment while it loads.

## Background audio

With `WebApp.backgroundAudioEnabled` an engine reports what its page plays (`onAudioChanged(PageAudio)`), takes commands (`controlAudio`), and can keep the page visible while it is out of sight (`keepInFront`). The host decides when, see `feature/webview/README.md`. Without the option nothing of this is attached, except for the `MediaSession.Delegate`: it also follows full screen videos, and then reports no sound.

| | System WebView | GeckoView 140 |
|---|---|---|
| In the background without this | Audio goes on, media with a picture is paused by Chromium. The process can be frozen at any time | Media goes on, but the page is told that it is hidden. The process can be frozen at any time |
| Reports playback | `AudioPageScript`, a page script that also supplies the Media Session API, which WebView switches off | `MediaSession.Delegate` (`GeckoAudio`) |
| `keepInFront` | Hides the change of window visibility from the WebView | Keeps the session active when its surface goes away |
| Audio focus | Taken by Chromium itself (`hasOwnAudioFocus`) | Not taken, so the host does |
| Unplugged headphones | Not handled, so the host does | Not handled, so the host does |

`PageAudioSources` picks one player when the page, its frames and popups have several.

Known limits:

- Only audio and video elements count, not sound made with Web Audio alone. Muted media and sounds shorter than 3 seconds are ignored.
- System WebView needs `DOCUMENT_START_SCRIPT` and `WEB_MESSAGE_LISTENER` (version 88 or so). A player inside a shadow DOM is missed when the user starts it with the browser's own controls.
- A page trusts nothing here, and neither does Shellify: a page can report any title, so titles are cut and shown as text only.
- An open System WebView page has to load again after the option is turned on.

## Full screen video

`onFullScreenVideoChanged(FullScreenVideo?)` tells the host which video fills the screen, so that it can float over other apps (see *Picture-in-picture* in `feature/webview/README.md`). `pauseMedia()` pauses the page with or without background audio.

- **System WebView** only says that something fills the screen. `WebViewVideoWatcher` asks the page about once a second what it is, only during full screen and while the page can be seen. So a change can be known up to a second late.
- **GeckoView** reports the size (`onFullscreen`) and play and pause through the media session, which `GeckoAudio` follows. Every frame around the player reports too, without a size, and those are ignored.

Known limits:

- System WebView: the frame of another site, such as an embedded player, cannot be read. It counts as a 16:9 video that plays, also when it is paused or is a game. `pauseMedia()` reaches it only with background audio; otherwise Chromium pauses it when its window is gone, and it can go on when the app is opened again.
- GeckoView: a video without sound or shorter than 3 seconds has no media session, so it is not reported.

## Safe Browsing (GeckoView)

Off by default, a global setting. `GeckoEngineManager.applySafeBrowsing` switches the check and the two
`browser.safebrowsing.features.{malware,phishing}.update` preferences together: GeckoView would otherwise
download Google's lists (`safebrowsing.googleapis.com`) even with the check off. `ShellifyApplication`
follows the stored setting from the start of the process, so a web app opened from its shortcut gets it too.

## Ad Blocking

`BrowserEngine.applyAdBlock(app)` applies the switches of an app. The host calls it for a new page, for a changed switch, and whenever the app comes to the front. What it does depends on the engine:

| | System WebView | GeckoView |
|---|---|---|
| Ad-block switch | Bundled ad list, by host and address | Gecko's tracking protection, per session |
| Tracker switch | Adds the bundled EasyPrivacy subset | Not shown: Gecko has the categories for the whole process only |
| Own rules of the app | Yes | Not shown |

### System WebView

`SystemWebViewEngine` asks `AdBlocker.shouldBlock` for every request except the page itself. A rule is one of:

- `example.com`: this host, with or without `www.`
- `*.example.com` in the bundled lists, `||example.com^` in own rules: the domain and all its subdomains. In the bundled lists this is only for domains that serve nothing but ads or tracking. `yandex.ru`, for example, stays exact, because people may use its other sites.
- text with a `/`: any address that contains it

`src/main/assets/easyprivacy_domains.txt` is a static selection from EasyPrivacy (EasyPrivacy authors, CC BY-SA 3.0). `ShellifyApplication` loads it at start; if that fails, no trackers are blocked and pages still load. There are no cosmetic rules, so an empty frame may remain where an ad was.

### GeckoView

Tracking protection works per session, so each app keeps its own switch. The lists come from Mozilla within about a minute after the first start of Gecko and are checked every 6 hours. Until then nothing is blocked. Ads and analytics are blocked, social networks are not: that list holds the scripts of "Sign in with Facebook".

`GeckoEngineManager` sets the address of the lists to `shavar.services.mozilla.com`. Gecko 140 would ask Remote Settings, but Mozilla's entries there end at version 140.0a1 and go on with 141.0a1, so the release 140.0 gets no lists and blocks nothing. Check this when GeckoView is updated, and remove `TRACKING_LISTS_URL` if the default works again.

Cookies are accepted from everyone (`CookieBehavior.ACCEPT_ALL`). `ACCEPT_NON_TRACKERS` would use the same lists for all apps at once, also for those with the switch off, and can break sign-in through another site.

### Ad blocker add-ons for GeckoView

An option in the global settings, shown once GeckoView is installed: the built-in lists alone (default) or uBlock Origin. The list of add-ons is `AdBlockAddon`. They are not part of the APK. When the user chooses one, Gecko downloads the current release from Mozilla and checks its signature. Shellify accepts only the ID in `AdBlockAddon`, a Mozilla signature, and the permissions and sites of the release that was reviewed. uBlock Origin (GPLv3) is not distributed by Shellify.

**Before adding another add-on**, check which hosts it contacts and what it sends, also when nobody uses it. Shellify promises no analytics, so an add-on that reports a client ID or its use does not belong in the list.

**If a later release asks for more**, the installation or update is refused and the settings say why. An installed version stays and keeps working. Look at the new permission, then extend the entry in `AdBlockAddon`.

**One add-on for all apps.** Extensions belong to the `GeckoRuntime`, and there is one per process. `AdBlockAddonManager` switches the chosen add-on on or off with the ad-block switch of the app in front. GeckoView apps in the background get the same meanwhile, including those with background notifications.

- At most one add-on is on: the old one is turned off before the new one starts. If an installation fails or is cancelled, the previous choice stays.
- The first load of a page waits until the add-on is in the right state, but at most 5 seconds. Then it loads anyway.
- A loaded page is not reloaded when another app comes to the front. Changing the switch in the app does reload.
- Changes run one after another and each one reads the wanted state again, so after quick switching the last app in front decides.
- **Incognito apps** never get an add-on: its storage is shared by all apps. They keep Gecko's tracking protection.
- **Tor and proxies:** `GeckoRouting.Guard` turns the add-ons off, and confirms that, before the route changes. If that fails, the app is not opened (`ERROR_TOR_ROUTING`, `ERROR_PROXY_ROUTING`). They stay off for all apps until the process ends, and cannot be installed or updated in that time.

**Requests:** none before the user chooses an add-on. See the table in `docs/legal/privacy.md`. Shellify never updates an add-on by itself; the add-ons update their filter lists while they are on. Gecko answers an update check with "nothing newer" also when the check failed, so the settings only say that no update was found.

**Backup and repair:** a backup carries the choice, not the add-on. After a restore on a device without the add-on, the built-in lists stay on and the settings offer the download. `checkProfile()` runs at the start of the main process and corrects the record when Gecko's profile was deleted by a repair, or when the record was lost and the add-on is still there: an add-on Shellify does not know of could not be turned off for Tor.

**Known limits:** the add-on's own settings, logger and popup are not reachable. Sites can notice an ad blocker. Settings and statistics of an add-on are shared by all GeckoView apps that are not incognito. Uninstalling GeckoView leaves Gecko's profile (`filesDir/mozilla`), and the add-on with it, so remove the add-on first.

---

## Tor Integration (Phase 2 additions)

`core:engine` now includes a full Tor daemon lifecycle stack backed by [Guardian Project](https://guardianproject.info) libraries:

- `info.guardianproject:tor-android`: embeds the Tor binary as an Android Service
- `info.guardianproject:jtorctl`: Java control connection that TorService uses for its daemon

### ProxyConfig

`sealed class ProxyConfig`: the route Gecko traffic takes.

| Subtype | Description |
|---------|-------------|
| `ProxyConfig.None` | No proxy (default; data object singleton) |
| `ProxyConfig.Socks5(host, port)` | SOCKS5 proxy, used for Tor on 127.0.0.1, with the port our daemon reports |
| `ProxyConfig.Http(host, port)` | HTTP/HTTPS proxy (future use) |

### TorState

`sealed class TorState`: Tor daemon lifecycle state exposed as `StateFlow<TorState>` from `TorManager`.

| Subtype | Description |
|---------|-------------|
| `TorState.Stopped` | Daemon not running (initial state) |
| `TorState.Connecting` | Daemon starting, circuit not yet established |
| `TorState.Ready` | Circuit established and Gecko pointed at our daemon's port; `loadUrl()` is unblocked |
| `TorState.Error(message)` | Tor could not be started, or died too often |

### TorManager

`TorManager` runs the Tor daemon and exposes `StateFlow<TorState>` for UI observation.

A *session* is any object that stands for something using Tor: the ViewModel of an open Tor app, a `GeckoViewEngine`, or one attempt of the background notification service. Sessions are tracked by identity, so releasing twice, or closing one of two sessions of the same app, never stops Tor too early.

**Public API:**

| Method | Description |
|--------|-------------|
| `ensureStarted(session, keepIdentity)` | Registers the session and starts TorService if it is not running |
| `awaitReady(session, timeoutMs, keepIdentity)` | Same, but suspends until the first circuit; returns false on failure or timeout |
| `release(session)` | Ends the session. The daemon stops with the last one only if no Tor app was let in (`GeckoRouting.isTor`); otherwise it runs until the process ends |
| `retry()` | Replaces a daemon that failed or hangs |
| `isSharedByAllApps: StateFlow<Boolean>` | Whether plain Gecko apps depend on Tor too, because a Tor app was used in this process |
| `newIdentity()` | Restarts the daemon, so that all apps get new circuits |
| `forceStop()` | Stops the daemon at once (panic wipe) |
| `stopAndAwait()` | Same, but returns only once the daemon is gone (`TorExit`) |
| `torState: StateFlow<TorState>` | Observable daemon state; consumers gate `loadUrl()` until `TorState.Ready` |
| `socksPort: Int?` | Our daemon's port while `Ready`, for Shellify's own requests outside Gecko (`core/pwa` `SiteRouter`) |

**Key design decisions:**
- A daemon that dies is restarted, at most `MAX_RESTARTS` times in a row. Until it is back, or if it gives up, Gecko requests fail; they never go out directly.
- A new identity is a new daemon rather than a `NEWNYM` signal: Tor may delay the signal, and connections that Gecko still has open would keep their old circuit. The entry relay stays the same, as Tor intends.
- Unless `WebApp.preserveTorIdentity` is set, a Tor session shares no circuit with sessions that were closed before it or are opened after it. The daemon is replaced when the next session opens, not when the last one closes, so that plain apps keep their connection. Tor apps that are open at the same time share the daemon, and a service worker that a closed app left behind may still use the new one.
- `TorManager` does NOT create its own `OkHttpClient` (per CONCERNS.md, there are already 4 independent instances and this would be a 5th).
- The port is not assumed. TorService silently takes another one if 9050 is in use, for example by Orbot, so `TorDaemonProcess` asks our daemon through its control socket, which other apps cannot open. A daemon that does not confirm its port is replaced and never reported as `Ready`.
- One daemon at a time. TorService does not wait for its daemon to end, and its broadcasts do not say which daemon they are about. Before a new one is bound, the old one is asked to stop (it then saves its entry relay) and the `:tor` process is ended. The new status receiver is registered only after that, so it cannot hear the old daemon.
- TorService is only bound, never started, and has no notification of its own. A started service is sticky: Android would bring the daemon back after the process has ended.

### GeckoRouting: one route for all Gecko apps

GeckoView allows one `GeckoRuntime` per process and has no proxy setting per session, so all GeckoView apps share one route. The first app decides it, until the process ends:

| The process is | Plain app | Tor app | App with a proxy (`WebApp.customProxy`) |
|---|---|---|---|
| direct | opens | opens, and moves everything to Tor | refused |
| on Tor | opens, on Tor | opens | refused |
| on a proxy | refused | refused | opens only with the same proxy and login |

Refused means that no session is opened and nothing is requested: `GeckoViewEngine` reports `ERROR_ROUTE_TAKEN`, and `feature:webview` restarts the process. `isTaken(route)` answers the same question in advance.

- `enter()` applies the route as Gecko preferences (`GeckoPreferenceController`), reads every value back, and only then returns `RouteEntry.READY`. Until then a Tor or proxy session is neither opened nor loaded. On `REFUSED`, the direct route is restored and `GeckoViewEngine` reports `ERROR_TOR_ROUTING` or `ERROR_PROXY_ROUTING`. If even that fails, no app of any kind gets in before a restart.
- The Tor or proxy app that starts the runtime reserves its route right then (`reserve()` in `createView()`), before it is unlocked or Tor is connected, because Gecko sends requests of its own from the start. Between the creation of the runtime and the first preference a few of them may still go out directly; no page is involved. Reserved Tor has no port, so those requests simply fail. A reserved route decides nothing: until the app calls `enter()` it has opened no session, so an app with another route may still take the process, a plain app after the direct route is restored. The Tor daemon also stops if the app closes before that.
- **Once a Tor app was let in, every GeckoView app goes through Tor until the process ends**, plain apps included. A plain app may be slower, sites may block it, and it has no connection when Tor is down, but a Tor app never goes out directly.
- A plain app does not move to the proxy of another app: that would show its traffic to whoever runs the proxy.
- While no daemon of ours is connected, Gecko is pointed at port 1, which no Android app can open. Otherwise another app that took the old port would receive the traffic.
- There is no way back once an app was let in: not when the last Tor app closes, not when Tor is switched off for it, not when the daemon fails. A closed app leaves service workers and unfinished requests behind (measured: up to a minute after closing), and Gecko sends those by whatever route is set at that moment.
- The preferences go to Gecko's default branch, which is not saved in the profile: a process killed in Tor mode starts again with a direct route.
- With Tor or a proxy, WebRTC, WebTransport and HTTP/3 are off, because they use UDP, which would go around it. On Tor this also applies to plain apps.
- With Tor or a proxy, everything in `bypassPrefs` is off, because it would reach the internet without Gecko's proxy. An app is refused if Gecko keeps any of it on.
- With Tor or a proxy, Gecko's player for HLS streams (`media.hls.enabled`) is off too. It is an Android player (`GeckoHlsPlayer`) that opens connections of its own and knows no Gecko proxy, so the audio of a radio station would go out directly. Sites that play a stream with a script such as hls.js should work, because Gecko loads the parts itself. A page that has only a bare `.m3u8` link plays nothing, neither sound nor video.
- With Tor or a proxy, speech synthesis (`media.webspeech.synth.enabled`) is off: the text goes to the speech engine of the device, another app with connections of its own.
- DRM media plays in no GeckoView app: `NotificationDelegateFactory` does not allow it, so Gecko never creates an Android DRM session. That matters here, because `GeckoMediaDrmBridgeV21` fetches a device certificate without Gecko's proxy. With Tor or a proxy `media.eme.enabled` is off as a second barrier.
- Before Gecko is updated, look for code that connects without Gecko's proxy (Java networking in the AAR, other apps that get data of a page) and add its preference to `bypassPrefs`.
- Do not go back to the JVM properties `socksProxyHost`/`socksProxyPort`: Gecko reads them again for each connection, so clearing them for a plain app sent the traffic of open Tor apps out directly.
- Loopback addresses are never proxied, which is Gecko's default.
- **Unreachable proxy:** `failover_direct` and `allow_bypass` are off, so requests fail with Gecko's own error (`ERROR_PROXY_CONNECTION_REFUSED`, `ERROR_UNKNOWN_PROXY_HOST`).
- **DNS:** Gecko sends host names to a SOCKS5 proxy and looks up nothing itself. For an HTTP proxy it would still prefetch names, so the SOCKS host is set there too, without a port: Gecko then forbids local lookups and uses the HTTP proxy only. The name of the proxy itself is looked up on the device.
- **Login:** Gecko has no setting for a SOCKS5 login, so `CustomProxy.login` is null there. An HTTP proxy asks with status 407, which `GeckoCertificatePromptDelegate` and `GeckoFilePromptDelegate` answer once from `GeckoRouting.appProxy`. A proxy of the whole device is not theirs: its question is left to Gecko, as without them. A refused login, or a proxy that asks although none is stored, cancels the load with `ERROR_PROXY_LOGIN`. With Basic, the login travels to the proxy in clear text.

The regression test is `app/src/androidTest/java/io/shellify/app/e2e/TorRoutingE2ETest.kt`.

