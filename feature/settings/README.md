# `feature:settings`

> Fine-tune every PWA individually, or configure Shellify globally: two settings panels, one module.

## Overview

`feature:settings` contains two distinct but related settings surfaces:

1. **App Settings**: per-PWA controls: category, fullscreen, ad-block, translation, lock, user-agent, isolated data, shortcut, delete.
2. **Global Settings**: app-wide controls: theme, dynamic color, accent color, language, backup, GeckoView management, and a "wipe all data" option.

Both panels live in the same module because they share the same `core:*` dependencies and are typically navigated to from the same flows.

## Purpose

- Give users granular, per-app control over privacy and UX features without requiring developer knowledge.
- Provide app-wide configuration (theme, language, backup) in one central location.
- Surface third-party open-source acknowledgements via the `LicensesScreen`.

## Key Classes / Files

### `AppSettingsViewModel`

```kotlin
class AppSettingsViewModel(
    private val getWebAppById: GetWebAppById,
    private val updateWebApp: UpdateWebApp,
    private val deleteWebApp: DeleteWebApp,
    private val clearIsolatedData: ClearIsolatedData,
    private val createShortcut: CreateShortcut,
    private val securityManager: SecurityManager,
) : ViewModel()
```

| Toggle / Action | Use case / Manager called |
|---|---|
| Fullscreen | `updateWebApp(appId) { it.copy(isFullscreen = ...) }`: only this field of the stored app changes, so a copy that is out of date cannot undo other settings |
| Ad-block | `updateWebApp(appId) { it.copy(adBlockEnabled = ...) }` |
| Translation enabled | `updateWebApp(appId) { it.copy(translateEnabled = ...) }` |
| Lock type (NONE / PASSWORD / SYSTEM) | `securityManager.setLockType(webAppId, lockType)` + `updateWebApp` |
| User-agent mode | `setUaMode(mode)`; `null` follows the global default. `UserAgentSheet` shows the choices here and in the global settings |
| Clear isolated data | `clearIsolatedData(webAppId)` |
| Create shortcut | `createShortcut(webApp)` |
| Delete | `deleteWebApp(webAppId)` → emit `NavigateToHome` |
| **Always incognito** | `update { it.copy(alwaysIncognito = !it.alwaysIncognito) }`: every launch uses an ephemeral session |
| **Tracker blocking** | `update { it.copy(trackerBlockingEnabled = !it.trackerBlockingEnabled) }`: enables EasyPrivacy domain list in `AdBlocker`. Hidden for GeckoView apps, where the ad-block switch also blocks trackers |
| **Background audio** | `toggleBackgroundAudio()`: sound goes on with the screen off or behind another app. An open app takes it over on return |
| **Picture-in-picture** | `togglePictureInPicture()`: a full screen video goes on in a small window when the user leaves. Never for locked, incognito or Tor apps, which the text of the switch says |
| **Allow HTTP** | `toggleAllowHttp()`: lets the app use plain HTTP. An open app takes it over on return or Retry |
| **Text size** | `setTextSize(percent)`: one of `TEXT_SIZE_CHOICES`, on top of the font size of the phone |
| **Page theme** | `setPageTheme(theme)`: same as phone, light or dark. Dark also darkens pages without a dark theme |

### Privacy section in `AppSettingsScreen` (Phase 2)

A new **Privacy** section was inserted between the **Control center** section and the **Browser Engine** section. It contains these toggle rows, backed by the methods above:

1. Always incognito: `Icons.Default.VisibilityOff`
2. Block trackers: `Icons.Default.Security` (TrackChanges fallback), only for System WebView apps
3. Allow HTTP: `Icons.Default.Http`

`WebApp.stealthMode` is stored but has no row and no effect yet.

### Page appearance

`DisplayCard` (`DisplaySettings.kt`) holds the rows for text size and page theme. They open a `ChoiceSheet`, the bottom sheet with one choice that `UserAgentSheet` uses too.

### Client certificates

The last rows of the Privacy & Security card (`components/ClientCertificateRows.kt`) list the client certificates remembered for the app,
one row per site with a **Reset** button. The hint tells how the app handles them: remembered, asked in every session (always incognito),
or never sent (Tor). GeckoView apps also get a line about the sites that cannot ask there. The certificate itself is chosen when the site asks for it, see `core/engine/README.md`.

### Tor section in `AppSettingsScreen` (Phase 2, Plan 05)

A **Tor** section was inserted after the **Browser Engine** section. It contains:

1. **Route through Tor** toggle (`settings_tor_enable`): enabled only when `engineType == GECKOVIEW`.
   Its description says that the other GeckoView apps then use Tor too until Shellify is closed
   (`settings_tor_enable_desc`), or, with `SystemWebView`, that Tor needs GeckoView (`settings_tor_requires_gecko`).
2. **Preserve Tor identity** toggle (`settings_tor_preserve_identity`): visible only when `useTor == true`.
   When off, the app gets new circuits when it is opened after all Tor apps were closed (see `core/engine/README.md`).
3. **New Tor identity** clickable row (`settings_tor_new_identity`): visible only when `useTor == true`.
   Clicking emits `AppSettingsCommand.NewTorIdentity`, which is forwarded by the NavHost caller to
   `ShellifyApplication.torManager.newIdentity()`. Activities and NavHost may access `core:*`
   infrastructure directly per CLAUDE.md §Known gap.

With Tor on, the icon is fetched through Tor as well (`SiteRouter`, see `core/pwa/README.md`). If Tor is not connected,
nothing is requested and a message appears below the icon row. Switching Tor ends a fetch that is under way.

New `AppSettingsViewModel` methods:

| Method | Effect |
|---|---|
| `toggleUseTor()` | Flips `WebApp.useTor`, removes a proxy, and persists |
| `togglePreserveTorIdentity()` | Flips `WebApp.preserveTorIdentity` and persists |
| `resetClientCertificate(choice)` | Forgets one remembered client certificate; the site asks again at its next connection |
| `onNewTorIdentity()` | Emits `AppSettingsCommand.NewTorIdentity` |

### Proxy row in `AppSettingsScreen`

**Use a proxy** (`components/ProxySettings.kt`) follows the Tor rows. It opens a dialog for the type (SOCKS5 or HTTP), the
address and, for HTTP only, a login: GeckoView cannot log in to a SOCKS5 proxy, so the dialog says that instead of offering fields without
an effect. It needs GeckoView like Tor. A proxy that is set can be turned off with either engine, after a confirmation,
because the app then shows the user's own address again.

Tor and a proxy replace each other, and a message says which one was turned off. `ProxyForm` holds what is typed until it is right; its
text form never contains the login. How the process keeps the proxies of several apps apart is described in `core/engine/README.md`.

| Method | Effect |
|---|---|
| `openProxyForm()`, `setProxyForm(form)`, `dismissProxyForm()` | The dialog and what is typed in it |
| `saveProxy()` | Stores the proxy and turns Tor off, or shows what is wrong |
| `requestProxyOff()`, `dismissProxyOffDialog()`, `removeProxy()` | Turns the proxy off after a confirmation and deletes its address and login |

### `AppSettingsScreen`

```kotlin
@Composable
fun AppSettingsScreen(
    webAppId: String,
    viewModel: AppSettingsViewModel,
    onNavigateToTranslate: (String) -> Unit,
    onNavigateToEdit: (String) -> Unit,
    onNavigateToShare: (String) -> Unit,
    onNavigateBack: () -> Unit,
)
```

Sections: **General** (fullscreen, UA mode) | **Privacy** (ad-block, isolated data, lock) | **Translation** | **Shortcut** | **Danger zone** (delete).

### `GlobalSettingsViewModel`

```kotlin
class GlobalSettingsViewModel(
    private val themeManager: ThemeManager,
    private val backupManager: BackupManager,
    private val geckoEngineManager: GeckoEngineManager,
    private val wipeAllData: WipeAllData,
) : ViewModel()
```

| Setting | Storage |
|---|---|
| Theme mode (Light/Dark/System) | `ThemeManager` → DataStore |
| Dynamic color | `ThemeManager` → DataStore |
| Accent color | `ThemeManager` → DataStore |
| Language (en/fr/ar) | `ThemeManager.selectedLanguage` → DataStore + `AppCompatDelegate` |
| Backup location + schedule | `BackupManager` |
| Restore | `BackupManager`; when the backup has website sign-ins, `restartApp` starts the app anew |
| GeckoView install / uninstall | `GeckoEngineManager.install()` / `.uninstall()` |
| Ad blocker for GeckoView apps: choose / cancel / update / remove (`AdBlockerItem`, shown once GeckoView is installed) | `GeckoEngineManager.adBlockAddons` |
| Wipe all data | `WipeAllData` use case → clears Room DB + DataStore + isolated profiles |

### `GlobalSettingsScreen`

Sections: **Appearance** | **Language** | **Backup** | **Browser Engine** | **About** (version, licenses link) | **Danger zone** (wipe all).

### `LicensesScreen`

Auto-generated by the `aboutlibraries` Gradle plugin at build time. Lists all third-party dependencies with their license text. Navigated to from the About section of `GlobalSettingsScreen`. The list loads in the background; screenshot tests pass a fixed `libraries` list instead.

## Dependencies

```kotlin
// feature/settings/build.gradle.kts
dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:engine"))
    implementation(project(":core:security"))
    implementation(project(":core:isolation"))
    implementation(project(":core:backup"))
    implementation(project(":core:theme"))
    implementation(project(":core:ui"))
}
```

Navigation targets (runtime):

- `feature:add`: "Edit app" button in `AppSettingsScreen`
- `feature:share`: "Share app" button in `AppSettingsScreen`
- `feature:translate`: "Configure translation" in `AppSettingsScreen`

## Usage / How to navigate here

### App Settings

```kotlin
composable("settings/{webAppId}") { backStackEntry ->
    AppSettingsScreen(
        webAppId = backStackEntry.arguments!!.getString("webAppId")!!,
        viewModel = viewModel(),
        onNavigateToTranslate = { navController.navigate("translate/$it") },
        onNavigateToEdit = { navController.navigate("add/$it") },
        onNavigateToShare = { navController.navigate("share/$it") },
        onNavigateBack = { navController.popBackStack() },
    )
}
```

Typically reached via long-press → "Settings" from `feature:home`, or from the `WebViewActivity` overflow menu.

### Global Settings

```kotlin
composable("global-settings") {
    GlobalSettingsScreen(viewModel = viewModel(), onNavigateBack = { ... })
}
```

Reached from the top-bar overflow menu on `HomeScreen`.

## Mermaid Diagram

```mermaid
graph LR
    subgraph App Settings
        ASS[AppSettingsScreen]
        ASS -->|fullscreen toggle| SWA[UpdateWebApp]
        ASS -->|adblock toggle| SWA
        ASS -->|lock type| SM[SecurityManager]
        ASS -->|clear data| CID[ClearIsolatedData]
        ASS -->|create shortcut| CS[CreateShortcut]
        ASS -->|delete| DWA[DeleteWebApp]
        ASS -->|edit| ADD[feature:add]
        ASS -->|share| SHARE[feature:share]
        ASS -->|translation| TRANS[feature:translate]
    end

    subgraph Global Settings
        GSS[GlobalSettingsScreen]
        GSS -->|theme / language| TM[ThemeManager\nDataStore]
        GSS -->|backup| BM[BackupManager]
        GSS -->|gecko install| GEM[GeckoEngineManager]
        GSS -->|wipe all| WAD[WipeAllData]
        GSS -->|licenses| LS[LicensesScreen]
    end
```

## Configuration

- **aboutlibraries**: configured in the root `build.gradle.kts`. The generated `aboutlibraries.json` is bundled in `feature/settings/src/main/res/raw/`. Rebuild after adding new dependencies to refresh the list.
- **GeckoView install UI**: the GeckoView install/uninstall buttons are only rendered when `GeckoEngineManager.isAvailable()` or the device supports it. Wrap in a feature flag if GeckoView is not shipped in the base APK.
- **Wipe confirmation**: `WipeAllData` is guarded by a two-step confirmation dialog (first tap: show warning; second tap: execute). Do not skip this guard; it is irreversible.
- **Backup storage**: configured via SAF (Storage Access Framework) `Uri` picker. The selected `Uri` is persisted in DataStore by `BackupManager`.
