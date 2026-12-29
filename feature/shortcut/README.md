# `feature:shortcut`

> Launcher entry points: a transparent trampoline for shortcut taps, and the picker a launcher opens to create a shortcut.

## Overview

`feature:shortcut` is a small module for what the launcher starts directly. Android requires that pinned launcher shortcuts target a concrete `Activity` class registered in the manifest. `ShortcutActivity` fulfils this contract without introducing any coupling between the shortcut infrastructure and `WebViewActivity` itself.

## Purpose

- Receive the `Intent` fired when the user taps a pinned home-screen shortcut.
- Extract the `webAppId` from the intent extras.
- Immediately start `WebViewActivity` with that ID and finish itself.
- Keep `:feature:webview` and `:core:shortcut` decoupled from launcher/manifest concerns.

## Key Classes / Files

### `ShortcutActivity`

```kotlin
class ShortcutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val webAppId = intent.getStringExtra(EXTRA_WEB_APP_ID)
            ?: run { finish(); return }
        startActivity(WebViewActivity.newIntent(this, webAppId))
        finish()
    }
}
```

- No layout is inflated — `setContentView` is never called.
- `android:theme="@android:style/Theme.NoDisplay"` prevents any window flash.
- Calls `finish()` immediately after forwarding, so it never appears in the back stack.

### `CreateShortcutActivity`

Answers `android.intent.action.CREATE_SHORTCUT`, so launchers list "Web app" in their own widget or shortcut menu. The user picks a web app and the launcher places its shortcut.

- The result comes from `PwaShortcutManager.createShortcutResultIntent`, which uses the same builder and icon code as an in-app shortcut. The shortcut opens `ShortcutActivity`, so the lock and isolation of the web app apply.
- It is exported, so any app can start it. It reads nothing but the action, never the caller's extras, and returns only the picked shortcut: name, icon and web app id. Closing it returns `RESULT_CANCELED` without data.
- The list has no lock of its own, because Shellify's home list has none either: locks are per web app. If a lock for the whole of Shellify is added, this screen must ask for it too.
- `FLAG_SECURE` follows the screenshot protection setting and is on until the setting is known.

Files: `CreateShortcutViewModel` (with `CreateShortcutUiState` and `CreateShortcutCommand`), `CreateShortcutScreen`, and `CreateShortcutServiceProvider`, which `ShellifyApplication` implements.

## Dependencies

```kotlin
// feature/shortcut/build.gradle.kts
plugins {
    id("shellify.android.library")
    id("shellify.compose")
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:locale"))
    implementation(project(":core:security"))
    implementation(project(":core:shortcut"))
    implementation(project(":core:theme"))
    implementation(project(":core:ui"))
    implementation(project(":feature:webview"))
}
```

`core:shortcut` provides the `EXTRA_WEB_APP_ID` constant and the shortcut intent contract. `feature:webview` provides `WebViewActivity.newIntent(...)`.

## Usage / How to navigate here

`ShortcutActivity` is never navigated to programmatically from within the app. It is only reached via the Android launcher when the user taps a pinned shortcut.

**Manifest declaration** (in `:app/AndroidManifest.xml`):

```xml
<activity
    android:name="io.shellify.feature.shortcut.ShortcutActivity"
    android:exported="true"
    android:theme="@android:style/Theme.NoDisplay"
    android:excludeFromRecents="true" />
```

`android:exported="true"` is required because the launcher fires the intent from outside the app process.

**Shortcut creation** (handled by `core:shortcut`'s `PwaShortcutManager`):

```kotlin
val shortcutIntent = Intent(context, ShortcutActivity::class.java)
    .putExtra(EXTRA_WEB_APP_ID, webApp.id)
    .setAction(Intent.ACTION_VIEW)

ShortcutManagerCompat.requestPinShortcut(
    context,
    ShortcutInfoCompat.Builder(context, webApp.id)
        .setShortLabel(webApp.name)
        .setIcon(IconCompat.createWithBitmap(iconBitmap))
        .setIntent(shortcutIntent)
        .build(),
    null,
)
```

## Mermaid Diagram

```mermaid
sequenceDiagram
    participant Launcher as Android Launcher
    participant SA as ShortcutActivity
    participant WVA as WebViewActivity

    Launcher->>SA: startActivity(Intent with webAppId)
    SA->>SA: onCreate — extract webAppId from extras
    alt webAppId missing
        SA->>SA: finish() — no-op
    else webAppId present
        SA->>WVA: startActivity(WebViewActivity.newIntent(webAppId))
        SA->>SA: finish()
        WVA-->>WVA: loads PWA session
    end
```

## Configuration

- **No display theme**: the `Theme.NoDisplay` theme prevents any window from appearing while `ShortcutActivity` is alive. If the Android version requires a visible window (rare edge case on some OEM launchers), switch to `Theme.Translucent.NoTitleBar`.
- **Back stack**: because `ShortcutActivity` calls `finish()` immediately, the user's back press from `WebViewActivity` returns to the launcher — not to `ShortcutActivity`. This is the correct behaviour for a shortcut launch.
- **Multiple PWA shortcuts**: each shortcut carries its own `webAppId` extra, so multiple shortcuts for different PWAs all target the same `ShortcutActivity` class — Android differentiates them by the intent extra, not by activity class.
