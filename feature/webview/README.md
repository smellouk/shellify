# `feature:webview`

> The full-screen browser that turns a saved PWA into a real app experience.

## Overview

`feature:webview` is the only non-Compose module in the `feature/` tree. It hosts `WebViewActivity`, a traditional `AppCompatActivity` that integrates the chosen browser engine (System WebView or GeckoView), applies per-app isolation, injects ad-blocking and translation, enforces the lock screen, and manages the fullscreen window state.

## Purpose

- Launch any saved `WebApp` in its own isolated browsing context.
- Apply the per-app engine selection at startup (system WebView vs. GeckoView).
- Apply the ad-block settings of the app (`BrowserEngine.applyAdBlock`) before a page loads, after a change, and when the app comes to the front.
- Inject the `TranslateBridge` JavaScript bridge when translation is enabled.
- Show a lock prompt (password or biometric) on every resume if a lock type is configured.
- Hide/show the status bar according to `webApp.fullscreen`.
- Persist and restore the browsing session across process restarts via `IsolationManager`.

## Key Classes / Files

### `WebViewActivity`

```kotlin
class WebViewActivity : AppCompatActivity(), WebViewServiceProvider
```

**Intent contract**

```kotlin
WebViewActivity.launchIntent(context, appId)           // a saved app, at its own address
WebViewActivity.openLinkIntent(context, appId, url)    // a saved app, at a link
WebViewActivity.previewIntent(context, url, name, allowHttp)  // a temporary app with default settings
```

To open a page in a saved app always use `openLinkIntent`. `previewIntent` knows nothing about the app's isolation, engine, privacy settings or lock.

**Links into a saved app**

- `WebViewViewModel.pendingLink` replaces the first page only. It is never written to the app, so clearing data or switching ad-block still goes to the app's own address.
- It is checked again before loading (http and https only) and waits behind the lock and, for Tor apps, `TorState.Ready`, like the app's own address. A link for an open Tor app goes through the same gate, because Tor may have stopped meanwhile. A failed start keeps the link: Retry, or another link, starts Tor again, and only the newest link is loaded, once.
- `documentLaunchMode="intoExisting"` and the `shellify://app/<id>` data send a link for an open app to that Activity (`onNewIntent`), so there is one session per app.
- Android keeps open tasks over an update of Shellify or a restart of the phone, but drops the extras of their intent. `appIdOf` then reads the app from the `shellify://app/<id>` data, otherwise the page would close at once.
- The link is dropped once the engine has been told to load it. Saved state keeps only a link that is still waiting, so a recreated Activity does not load it over where the user has gone since.
- When the app moves to another partition (see *Session partition*), the page is closed, so its link goes with it: `linkForNextSession` is opened once in the new session. An incognito session passes on only a link that is still waiting, never one it has shown, because a normal session would store the address. From `onPartitionLeft()` until the restart the old session loads nothing, and a link that arrives then waits for the new one.
- `commands` replays its last value when the Activity returns to the foreground. `onLoadHandled` clears a `LoadUrl` from it for the same reason, and `onPageCommandHandled` a `Reload` or `LoadReadingMode`.
- If the app no longer exists, the Activity says so and closes with its task.

**A changed address**

The settings can change the address of an app while it is open. The Activity compares the stored address with its own each time it returns to the front (`onAddressRead`) and loads a new one once, through the same gate as the first page. Other changes never cause this. It does not follow the address live, because the settings save every letter while the user types. A locked app opens at the new address after unlocking, and a link that is still waiting goes first. Something that is not an http or https address is ignored.

**Lifecycle responsibilities**

| Lifecycle method | Action |
|---|---|
| `onCreate` | Read the app id → `GetWebAppById` → `attachProfile()` → `restoreSession()`; `loadUrl()` follows once the app is unlocked (and Tor is ready) |
| `onNewIntent` | The app is already open: hand its link, if any, to the ViewModel |
| `onSaveInstanceState` | Keep a link that has not been loaded yet |
| `onResume` | If lock type != NONE: show lock prompt; block interaction until unlocked |
| `onPause` | `IsolationManager.saveSession(webAppId)` |
| `onDestroy` | Engine teardown; `IsolationManager.onSessionEnd(webAppId)` |
| `onBackPressed` | If a popup overlay is open: dismiss the topmost (`engine.closeTopPopup()`); else if the search bar is open: close it; else if engine can go back: `engine.goBack()`; else: `finish()` |

**Popup windows (OAuth / "Sign in with Google")**

When a page calls `window.open()` (e.g. the Google sign-in consent popup), the engine creates a popup view and the Activity displays it as a full-bleed overlay in `container` via `BrowserEngineCallback.onShowPopup` / `onClosePopup`, tracked in `popupOverlays`. For System WebView popups the Activity re-applies the per-app isolation profile (`isolationManager.attachProfile`) so sign-in cookies share the app's store; GeckoView popups inherit the parent `contextId` and need no extra wiring. Back-press dismisses the topmost popup before navigating the main page.

**Pull-to-refresh and page scrolling**

`SwipeRefreshLayout` asks `engine.canScrollUp()`, which covers inner scroll containers, iframes and pages that handle touches themselves, not only the document's scroll position. It is off while a popup overlay is shown.

**Insets**

The window is edge-to-edge, so the Activity pads `container` with the system bar, cutout and keyboard insets. The keyboard inset is consumed there; views inside the container must not apply it again.

**File uploads**

`FileChooserLauncher` owns the system file picker for `<input type="file">` on both engines. It accepts only `content://` URIs that do not belong to Shellify itself, so another app cannot trick a page into receiving Shellify's private files. Cancelling, a device without a picker and Activity teardown all answer the page, so it can ask again.

**Client certificates (mTLS)**

`ClientCertificateLauncher` connects the Activity to the process-wide `ClientCertificateManager` (see `core/engine/README.md`). The manager may open Android's certificate chooser only while the app is resumed and unlocked. A question that is open during an Activity recreation is asked again in the new Activity. Closing the app ends its certificate session, after the engine is destroyed. `BackgroundNotificationService` uses a remembered certificate or none, and never asks.

**Links**

The control center shares, copies and opens links, and opens the page in a browser. `WebViewLinkActions` owns the system UI (share sheet, clipboard, browser, dialog); `WebViewViewModel` decides what may happen.

- The address is read from `engine.getCurrentUrl()` at the moment of the tap, so it is right after in-page navigation (`pushState`).
- All of them do nothing until the app is unlocked, and the control center is not shown before that.
- `linkEvents` has no replay, so an address is not kept in memory for a later collector.
- A typed link goes through `ParseWebLinkUseCase`: http and https only, https when no scheme is given. It then loads like any other navigation in the app, including links to other domains. A Tor app accepts links only once Tor is ready.
- After `onPartitionLeft()` they do nothing, because the control center can still be open over the hidden page. A typed link moves to the new session by the same rules as a shared one.
- Copied links are marked sensitive for incognito and Tor apps only, because the clipboard preview and keyboards would otherwise show them.
- **Open in browser** leaves the app's isolation. An app with Tor or a proxy does not offer it, and `onOpenInBrowser()` refuses it as well, because the browser would contact the site with the user's real address. An always-incognito app asks first.
- `ExternalBrowser` always names the browser it starts: the default one, or a chooser with all of them when none is set. An unnamed intent could end in the site's own app, or in Shellify again. Without a browser a toast says so.

**Find in page**

The control center opens `FindInPageBar` above the page: a text field, the match count, previous, next and close. All apps have it, because a search never leaves the page.

- `FindInPageController` is the part of `WebViewViewModel` that decides. It drops answers to an older text, and closes the bar with the page it searched: on a new page, in reading mode, and when the app leaves its partition.
- `WebViewFindInPage` is the view side. It passes the searches to `BrowserEngine` and moves the page below the bar, so that a match at the top of the page stays visible.
- The searched text is kept in memory only, never in the saved instance state. For the same reason `PrivateTextInput` asks the keyboard not to learn from it (`IME_FLAG_NO_PERSONALIZED_LEARNING`), in all apps. Whether it obeys is up to the keyboard.

**Plain HTTP**

A page that needs *Allow HTTP* shows `WebLoadError.HttpBlocked`, which sends the user to the settings of the app. The Activity reads the stored setting again before each reload and when it returns to the front, so Retry works without reopening the app. Back returns to the page before, which is still loaded (`onBlockedPageLeft`). `BackgroundNotificationService` does not open such a page either. See `core/engine/README.md`.

**Network log**

`NetworkRequestLogger` keeps the requests of the current session in memory and also stores them for the history screen. For always-incognito and Tor apps it stores nothing.

**Notifications of sites**

Both engines end in `PwaNotificationDispatcher`, which checks permission, quiet hours and the daily limit and then posts. The Android tag of a notification is made of the app id and a hash of the site's tag, so a notification with the same tag replaces the old one, apps cannot touch each other's, and nothing has to be remembered: closing still works after the process was restarted. `close()` ignores quiet hours and permissions because it only takes away. A replacement that arrives in quiet hours is dropped and the old text stays. Every replacement counts for the daily limit and gets its own line in the history. Posting and closing run one after the other, or a quick `close()` would come before the notification is shown.

A private app (`WebApp.isPrivate`: locked, always incognito or Tor) gets a neutral "New notification" without text, name and icon, and it is secret, so it is not on the lock screen. The site's text is only in the history. The dispatcher reads the stored app for this right before it posts, because an open page and the background session keep an older copy. A tap opens the Activity, which asks for the lock. The notification channel still has the name of the app, or it could not be found in Android's settings. `BackgroundNotificationService` does not name a private app in its own notification either, and follows the app while it runs.

Every web app has a group of its own in the notification shade, with a summary from the first notification on. Without one, Android puts the notifications of all web apps under a summary that opens Shellify and clears them all. A tap on our summary opens the web app like a tap on a notification does, lock included. It does not cancel itself, because Android would clear the whole group with it, so the notifications stay until they are tapped or swiped away. For a private app the summary has the neutral text and is secret too. `close()` removes the summary with the last notification. Android 11 and older leave it behind when the last notification is tapped, so `onAppOpened()` removes it when the app comes to the front. Android 16 still merges the groups itself when there are many small ones (6 with fewer than 3 notifications each); an app cannot prevent that.

**Downloads**

`BrowserEngineCallback.onDownload` goes to `DownloadLauncher`, which asks for the storage permission on Android 8 and 9 and then hands the request to `DownloadController`. The controller belongs to the process (`WebViewServiceProvider.downloads`), so closing the web app does not cancel a download that no longer needs its page. It shows a toast when a download starts, is saved, or fails.

`DownloadService` is a foreground service (type `dataSync`) that runs while there are downloads. It shows one notification with a progress bar for all of them and keeps Android from freezing or ending the process while another app is in front. The bar only moves back and forth when the site does not say how large the file is. `DownloadNotifications` builds it, and also the notification that stays when a file was saved (a tap opens the Downloads folder) or failed. On Android 13 and later the first download asks for the notification permission; without it the download works the same, only the notifications are missing.

For a private app (`WebApp.isPrivate`: locked, always incognito or Tor) the notifications do not name the file and stay off the lock screen. One private download is enough to hide the names in the shared bar. `DownloadController` asks for this at the start and again at the end, so a lock that was set during the download counts. Toasts still name the file: they are gone after a few seconds and are not kept anywhere.

Files from incognito and Tor apps stay in Downloads after the session ends.

**Background audio**

For an app with `backgroundAudioEnabled`, sound goes on when the screen is off or another app is in front. The page stays in its Activity: nothing is moved to the service.

- `WebAppAudio` connects the engine of one Activity with `BackgroundAudioController`, which belongs to the process (`WebViewServiceProvider.backgroundAudio`). One web app plays at a time: a second one pauses the first.
- `BackgroundAudioService` is a foreground service (type `mediaPlayback`). It shows the notification and holds the media session for headsets, and keeps Android from freezing or ending the process. It starts as soon as something plays, while the app is still in front, because Android 12 and later refuse a start from the background. If it is refused, the page is paused.
- `AudioInterruptions` pauses the page when headphones are unplugged. It takes audio focus only for GeckoView, because Chromium does so itself.
- It ends when the user taps stop or swipes the notification away, 10 minutes after a pause, after 15 seconds without a next track, when the web app is closed or its task is removed, when the option is turned off, and when the app is deleted or its data is cleared.
- A deleted app that is still open loads an empty page at once, with or without the option.
- A web app plays on the route it was opened with. No other route gets into the process meanwhile, and a changed proxy or Tor setting stops the sound before the page opens again.
- One app plays at a time. The one that has to be silent can still report a new title before its pause arrives, so `BackgroundAudioController` ignores it until it says that it is silent. Otherwise both would pause each other.
- The stop command is sent before the page is closed or its listener is removed. Both engines deliver in that order: Chromium sends the message ahead of closing its channel, and Gecko handles session events one after the other.
- **Privacy:** locked, always-incognito and Tor apps get a neutral text without name, title and icon (`WebApp.isPrivate`, `AudioSession.of`). Their notification has no media style and is secret, so it is not on the lock screen. The media session of Android gets the same neutral text. It has its own id: without the notification permission Android shows only media notifications, and the title of the last app would stay. A proxy alone does not count as private: it says how an app connects, not that its use is secret. It is never named.
- **Notification permission** (Android 13 and later): without it the media controls of other apps are still there, but the plain notification of a private app is not, and nothing visible could stop its sound. So `WebAppAudio` asks for the permission when a private app starts to play, however it became private. `NotificationPermissionRequest` is shared with the downloads: once per Activity and not again after a refusal. After a yes the service shows its notification again. After a no the sound can still be stopped in the web app, with a headset, or in Android's list of active apps.
- A tap opens the Activity through `launchIntent`, so an app that has to be unlocked still asks for it.

**What a page asks (GeckoView)**

`WebViewPagePrompts` shows the `PagePrompt`s of the engine, one at a time and in order (`PagePromptQueue`). Lists open as a bottom sheet (`PageChoiceSheet`), everything else as a dialog (`PagePromptDialog`, `PageDateTimeDialog`). System WebView brings its own dialogs.

- They stay hidden, and unanswered, while the app is locked or its video floats in a small window.
- `PageDateTime` holds the rules of the date and time fields: limits, first page of the calendar and the text the page gets. A week is chosen by one of its days.

**Picture-in-picture**

When the user leaves the app (home or recent apps) while a full screen video plays, the video goes on in a small window over other apps. The user switches it on per app (`pictureInPictureEnabled`, off at first). Android has its own switch too, for Shellify as a whole.

- `WebAppPictureInPicture` decides. Android 12 and later open the window themselves, so its parameters are kept up to date while the video plays (`setAutoEnterEnabled`). Older versions are asked in `onUserLeaveHint`. The shape follows the video, within Android's limit of 2.39 to 1.
- **Privacy:** never for a private app (`WebApp.isPrivate`: locked, always incognito or Tor). The stored app is followed, so a lock that is set or the switch turned off while the window floats closes it. A preview has no stored app and does not float either. The window also closes when the app leaves its partition or route.
- In the small window everything over the page is transparent: the App controls button, bars and messages. They come back with the full size, and the video stays in full screen.
- Closing the small window pauses the page, also with background audio. Android reports that as "no longer in picture-in-picture" with a stopped Activity, before or after `onStop`. Turning the screen off only stops the Activity, so it does not count.
- Back leaves full screen first (`BrowserEngine.exitFullScreen()`).
- GeckoView shows full screen in the page's own view, System WebView in an extra one (`fullScreenView`).
- The small window has no buttons for play and pause.

**Feature toggles applied in `onCreate`**

| Feature | Condition | Call |
|---|---|---|
| Ad-block | always | `browserEngine.applyAdBlock(webApp)`; see `core/engine/README.md` for what each engine does |
| Plain HTTP | always | `browserEngine.applyAllowHttp(webApp)`, set by the engine itself in `createView` |
| Background audio | `webApp.backgroundAudioEnabled` | `browserEngine.applyBackgroundAudio(webApp)`; a change is taken over when the app returns to the front |
| Text size and page theme | always | `browserEngine.applyDisplay(webApp)`, set by the engine itself in `createView`, and again when the app comes to the front, its settings change or the font size of the phone changes |
| Translation | `webApp.translationConfig.enabled` | `translateBridge.attach(engineView, targetLanguage)` |
| Fullscreen | `webApp.fullscreen` | `WindowInsetsControllerCompat.hide(SYSTEM_BARS)` |
| Engine type | `webApp.engineType == GECKO` | swap `GeckoViewEngine` for `SystemWebViewEngine` |

### `WebViewServiceProvider`

Interface that `ShellifyApplication` implements. `WebViewActivity` casts `applicationContext` to this interface to obtain its dependencies without a DI framework:

```kotlin
interface WebViewServiceProvider {
    val themeManager: ThemeManager
    val passwordManager: PasswordManager
    val geckoEngineManager: GeckoEngineManager
    val adBlocker: AdBlocker
    val isolationManager: IsolationManager
    val dataCleaner: IsolatedDataCleaner
    val saveWebApp: SaveWebApp
    val updateWebApp: UpdateWebApp
    val getWebAppById: GetWebAppById
    val observeWebApp: ObserveWebApp
    val downloads: DownloadController
    val backgroundAudio: BackgroundAudioController
    val clientCertificates: ClientCertificateManager
    val isRecoveryNeeded: Boolean
}
```

## Dependencies

```kotlin
// feature/webview/build.gradle.kts
plugins {
    alias(libs.plugins.shellify.android.library)
    // NOTE: shellify.compose is NOT applied, no Compose in this module
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:engine"))
    implementation(project(":core:isolation"))
    implementation(project(":core:security"))
    implementation(project(":core:translate"))
    implementation(project(":core:ui"))
}
```

## Usage / How to navigate here

`WebViewActivity` must be started via an explicit `Intent` (not NavController) because it is an `Activity`, not a Composable:

```kotlin
// From HomeScreen card tap:
val intent = WebViewActivity.launchIntent(context, webApp.id)
context.startActivity(intent)
```

It is also the target of `feature:shortcut`'s `ShortcutActivity` trampoline.

## Mermaid Diagram

```mermaid
sequenceDiagram
    participant Launcher as Caller (Home / ShortcutActivity)
    participant WVA as WebViewActivity
    participant IM as IsolationManager
    participant Engine as BrowserEngine
    participant Lock as SecurityManager

    Launcher->>WVA: startActivity(webAppId)
    WVA->>WVA: onCreate: GetWebAppById(webAppId)
    WVA->>IM: attachProfile(webAppId)
    IM-->>WVA: profile attached
    WVA->>IM: restoreSession(webAppId)
    IM-->>WVA: session state restored
    WVA->>Engine: loadUrl(webApp.url)
    Engine-->>WVA: page loaded

    note over WVA: onResume
    WVA->>Lock: checkLock(webAppId)
    alt lock required
        Lock-->>WVA: show lock prompt
        WVA->>WVA: block interaction
        WVA->>Lock: user authenticates
        Lock-->>WVA: unlocked
    end

    note over WVA: onPause
    WVA->>IM: saveSession(webAppId)

    note over WVA: onDestroy
    WVA->>Engine: teardown()
    WVA->>IM: onSessionEnd(webAppId)
```

## Configuration

- **Manifest registration**: `WebViewActivity` must be declared in `:app/AndroidManifest.xml` with `android:exported="false"` (launched only by internal intents) and `android:documentLaunchMode="intoExisting"` to prevent multiple instances of the same PWA.
- **Configuration changes**: the Activity handles folding, resizing, rotation, density, dark mode, font scale and input devices itself (`configChanges`), because recreation destroys the engine and restarts the web app. A locale change still recreates it.
- **GeckoView runtime**: initialized lazily by `GeckoEngineManager` in `ShellifyApplication.onCreate()`. If GeckoView is not bundled, `geckoEngineManager.isAvailable()` returns `false` and the activity falls back to system WebView automatically.
- **Fullscreen handling**: uses `WindowInsetsControllerCompat` (Jetpack) for API-agnostic status/nav bar hiding. The window flag `FLAG_KEEP_SCREEN_ON` is set when fullscreen is active.
- **Ad-block lists**: System WebView uses the lists bundled in `core:engine`; GeckoView downloads Mozilla's tracker lists. A changed switch reloads the page.

## Phase 2 Privacy Additions

### Stealth mode

`WebApp.stealthMode` is stored but not acted on yet: Android recents always show the name and icon of the app (`applyTaskDescription`).

### Cookie auto-wipe

`WebApp.cookieAutoWipe` is stored but not acted on yet: nothing in this module clears the profile when the app is closed.

### alwaysIncognito: `initWithApp`

When `app.alwaysIncognito = true` and the intent does not already have `EXTRA_INCOGNITO = true`, `initWithApp` sets `isIncognitoSession = true` and passes a fresh ephemeral partition id to the ViewModel before the WebView is constructed. `onSessionEnd` then discards that partition. `BackgroundNotificationService` is not started for such an app: it would reopen the site in the persistent partition.

### Session partition: `sessionIsolationId`

The partition a session runs in (private, category shared space, or ephemeral) is `viewModel.sessionIsolationId`. Never write it into `app.isolationId`: the ViewModel saves the whole `WebApp`, so the app would permanently lose its private partition.

An engine keeps the partition it was created with, and reopening an app only brings its running activity to the front. The Activity therefore follows `ObserveSessionPartitionUseCase`, also in the background. Once `viewModel.hasLeftPartition(...)` is true (sharing toggled, category changed or deleted, incognito, Tor or the proxy changed) it hides its content at once and calls `recreate()` when it is next visible. The new instance ends the old session, drops the old ViewModel and opens the right partition; the page restarts at `linkForNextSession` (see *Links into a saved app*), or else at the app's URL. A session with Tor or in incognito passes on only a link it has not opened yet. `BackgroundNotificationService` follows the same flow and reopens its GeckoView session.

Both new sessions resolve the user agent again before their first load. A user agent change alone reloads the page on return; when the partition changed too, only the restart loads it. A load that is due on return, such as a link opened from another app, waits for that check, so it is sent once, with the new user agent, and no reload cancels it. While Tor is down, the page keeps its content and is loaded again once Tor is back (`onUserAgentChanged()`).

### Control center rows

A setting changed here, the notification permission and *wipe and unlock* are saved with `UpdateWebAppUseCase`: one change at a time, in the order they were made, and only that field. The open app is an older copy, so saving it whole would undo what the settings screens saved meanwhile, a lock included. The notification permission and quiet hours changed in the settings apply to the open app at once (`WebViewViewModel.onNotificationSettingsRead`).

`WebViewControlCenterSheet` gained a new row:
- **Open incognito**: clickable row (no Switch), callback `onOpenIncognito` → `startActivity(incognitoIntent(context, pwaApp.url))` in the Activity.

### Panic button: PRIV-04

**Icon placement:** A `Warning` icon is rendered in the top-right toolbar area via a dedicated `addPanicOverlay()` composable overlay. It uses `statusBarsPadding()` to sit just below the status bar.

**Long-press threshold:** `detectTapGestures(onLongPress = { ... })` fires when the user holds for ≥2000ms (Compose's default threshold). `onPanicLongPress()` is called, setting `uiState.showPanicConfirm = true`.

**ConfirmDialog:** When `showPanicConfirm = true`, `ConfirmDialog` renders with:
- `icon = Icons.Default.Warning`, `isDestructive = true`
- title: `R.string.webview_panic_confirm_title` ("Wipe all data?")
- body: `R.string.webview_panic_confirm_body`
- confirm: `R.string.webview_panic_confirm_button` ("Wipe everything")
- onConfirm → `viewModel.executePanicWipe()`
- onDismiss → `viewModel.onPanicDismiss()`

**6-step wipe sequence** (in `WebViewViewModel.executePanicWipe()`):
1. `dataCleaner.clearAll()`: every private partition and every category's shared space
2. `deleteAllAppsUseCase()`: removes all rows from `web_apps` table (Room transaction)
3. `themeManager.clearAll()`: clears `pwa_theme` DataStore
4. `passwordManager.clearAll()`: clears `pwa_password` DataStore
5. `_uiState.update { it.copy(showPanicConfirm = false) }`: reset dialog state
6. `_commands.emit(WebViewCommand.NavigateHome)`: `collectCommands()` calls `finish()`

**NavigateHome handling:** `collectCommands()` in `WebViewActivity` handles `WebViewCommand.NavigateHome` by calling `finish()`. The back stack returns to `HomeScreen`, which now shows an empty app list.

### Tor integration: TOR-01 through TOR-05 + D-07

**TorManager wiring:** `ShellifyApplication` exposes `override val torManager by lazy { TorManager(this) }` and `WebViewServiceProvider` declares `val torManager: TorManager`. `WebViewViewModel.Factory` passes it through.

**Traffic-leak prevention gate (T-02-23):** `WebViewViewModel.onAppReady(app)` routes initial page loads. For Tor apps (`app.useTor == true`), it calls `torManager.ensureStarted(...)` and emits `WebViewCommand.LoadUrl` only once `torState` is `Ready`. Without a `TorManager` it shows an error instead of loading. Non-Tor apps receive `LoadUrl` immediately. `WebViewActivity.startLoading()` calls `viewModel.onAppReady(pwaApp)` instead of `engine.loadUrl()` directly.

**Second gate (GeckoViewEngine):** `loadUrl()` of a Tor app opens its Gecko session only after `GeckoRouting.enter()` has confirmed the proxy. If Gecko refuses it, the error screen shows `WebLoadError.TorUnavailable` and nothing is loaded.

**Plain apps on Tor:** Once a Tor app was used, all GeckoView apps use Tor until the process ends; see `core/engine/README.md`. If a plain one fails while Tor is down, it shows `WebLoadError.SharedTorDown`. Its Retry waits for a daemon that is connecting, or replaces one that failed, and the page is loaded again when Tor is back.

**Bootstrap chip:** `addTorBootstrapChipOverlay()` adds a composable overlay in the top-left toolbar area. When `uiState.torState is TorState.Connecting`, an `AnimatedVisibility` block renders a pulsing `VpnLock` icon + `R.string.webview_tor_connecting` label (0.5→1.0 alpha, 1200ms repeat). The chip fades out (`tween(300)`) when the state transitions to `TorState.Ready`.

**Incognito badge:** The same overlay renders an `Icons.Default.VisibilityOff` badge (18dp, 72% alpha) when `uiState.isIncognitoSession == true`. The Activity calls `viewModel.onIncognitoSession()` after ViewModel creation when the incognito flag is set.

**Identity rotation:** `WebViewControlCenterSheet` shows a "New Tor identity" row (`Icons.Default.Refresh`, `R.string.webview_control_new_tor_identity`) only when `pwaApp.useTor == true`. Tap calls `viewModel.onNewTorIdentity()` → `torManager.newIdentity()` → emits `WebViewCommand.NewTorIdentityRequested`. The `torState` flow cycles `Ready → Connecting → Ready` while the daemon is replaced. A session opened by `onAppReady()` waits for a new identity in the same way unless `WebApp.preserveTorIdentity` is set.

**Session lifecycle:** A Tor session lasts from `onAppReady()` to `onSessionEnd()`/`onCleared()`, so Tor keeps running while the app is in the background and the page is not reloaded on return. `WebViewActivity.onStart()` calls `viewModel.onSessionStart()`, which starts a daemon again that died in the background, where Android may refuse a restart. If a page failed while Tor was down, it is reloaded once when Tor is back.

**Background notifications:** `BackgroundNotificationService` holds its own Tor session. It opens the page of a Tor app only once Tor is ready and the route is confirmed, and stops itself otherwise. It creates the Gecko runtime right before it asks for the route: Gecko answers only while it runs, and in a new process nothing else has started it. When the partition changes, it closes the running session or abandons the pending attempt first, releases that Tor session and goes through the same gate again with a new one.

**Apps with a proxy:** `GeckoViewEngine` opens their session only after `GeckoRouting.enter()` has confirmed the proxy, as for Tor. System WebView has no route per app, so such an app does not open without GeckoView. An unusable or unreachable proxy ends in `WebLoadError.ProxyUnavailable`, a missing or refused login in `WebLoadError.ProxyLogin`. Neither is ever loaded directly instead.

**An open app changes its partition or route:** `restartWhenPartitionChanges()` watches `SessionPartition` (isolation, incognito, Tor and proxy). On a change it hides the page and closes the engine at once, also in the background, so that the old session does not go on talking to the site on the old route. Background audio ends with it: sound never keeps a session on a route or partition that the app has left. The activity is recreated with a new session when the user returns to it.

**Another route is in use:** A process has one route: a proxy, or Tor and the direct one. An app that needs another one cannot load anything (`GeckoRoute` in `core/engine/README.md`) and needs a new process, which `ProcessRestart` provides:

- `initWithApp()` restarts at once, before anything is shown, if nobody can notice it: no other web app is open, and no download, backup, installation, background notification or background audio (playing or paused) is under way.
- Otherwise the app shows `WebLoadError.RouteTaken` with a *Restart* button. It waits up to half a minute for a backup or an installation, and gives up with a message if that is not enough. Until then background audio goes on. Then it ends the audio, closes the other web apps and `BackgroundNotificationService`, and opens the app, with its link, in the new process. From then on (`isRestarting`) neither `onStop()` nor a late command starts the service again: it could take the route first in the new process.
- A preview never restarts by itself, because the form it belongs to is still being filled in.

**Leaving Tor:** Only a new process has a direct route again. `TorExit` ends the process, after a running backup, downloads that go on without their page, and pending database and cookie writes are done, in two cases:

- Shellify was closed in the recent apps and no Tor app is left, but `BackgroundNotificationService` still serves a plain app. Android then starts the service again for that app (`START_REDELIVER_INTENT`), in a new process with a direct route. Without the service, Android ends the process itself.
- The user taps "Stop Tor and close Shellify" in the service notification, which is offered while the process is on Tor. This also ends the background notifications, of Tor apps too, until an app is opened again.

While it waits for a download, everything is closed but Shellify can be used as usual; the process then ends only if Shellify is unused once the download is done. A second "Stop Tor and close Shellify" closes everything again.

If the user opens Shellify again before Gecko quits, also while the exit still waits for a backup, the exit is called off and Tor is started again if it was already stopped. Later than that it cannot be called off: `TorExitHost` (module `app`) then hands the new activity to `ReopenActivity`, which opens it again in the new process.

**Retry:** The connecting overlay's Retry button calls `viewModel.onTorRetry()`, which replaces the daemon.
