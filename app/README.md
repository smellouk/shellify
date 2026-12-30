# app

> Android application module: the single deployable APK that wires every core and feature module together.

## Overview

The `:app` module is the entry point for Shellify. It owns no business logic of its own; instead it assembles the dependency graph, declares the navigation graph, and hosts `MainActivity`.

Key files:

- `ShellifyApplication.kt`: custom `Application` subclass; manual DI container using `lazy val`s; implements the `*ServiceProvider` interfaces the other modules cast it to (`WebViewServiceProvider`, `BackupServiceProvider`, ...)
- `StartupWork.kt`: which part of the startup work each process needs; Android runs `ShellifyApplication` in all of them
- `TorExitHost.kt`: what `TorExit` (`feature:webview`) needs from the application to end the process
- `ProcessRestarter.kt`: ends the process and opens an app in a new one, if the running process belongs to another proxy, Tor or the direct route; gives up with a message if a backup or an installation keeps it waiting. Background audio, also paused, holds back an automatic restart; one the user asks for stops it first
- `presentation/ReopenActivity.kt`: opens an app again once the ending process is gone; runs in its own process
- `presentation/MainActivity.kt`: single Compose activity; edge-to-edge, locale wrapping, theme reveal animation, `FLAG_SECURE` screenshot protection, deep-link handling
- `presentation/navigation/AppNavigation.kt`: `NavHost` with all route definitions and the bottom navigation bar (Home, Categories, Shortcuts, Settings)
- `presentation/navigation/Screen.kt`: sealed class of typed route strings
- `src/main/res/values/strings.xml`: English string resources
- `src/main/res/values-fr/strings.xml`: French translations
- `src/main/res/values-ar/strings.xml`: Arabic translations
- `src/main/res/xml/network_security_config.xml`: network security policy
- `src/main/res/xml/backup_rules.xml`: Auto-Backup inclusion/exclusion rules
- `src/main/res/xml/file_paths.xml`: `FileProvider` path configuration
- `src/androidTest/`: all instrumented tests of the project (navigation, consent gate, deep links, web apps, Tor, backup and more)
- `src/test/`: unit, Konsist and Roborazzi screenshot tests

Namespace: `io.shellify.app` | minSdk: 26 | targetSdk: 36

## Purpose

`:app` solves two problems:

1. **Dependency assembly**: no Hilt or Dagger. `ShellifyApplication` constructs every singleton exactly once using Kotlin `lazy`, in the correct order (crypto first, then database, then repositories, then use cases, then managers).
2. **Navigation shell**: it provides a stable `NavHost` that feature modules never need to import; features expose composables and the app module wires them to routes.

## Usage

### Running the app

```bash
./gradlew :app:installDebug
```

### Running instrumented smoke tests

```bash
./gradlew :app:connectedAndroidTest
```

### Running Roborazzi screenshot tests

```bash
# Record golden images (first time or after intentional UI change)
./gradlew :app:recordRoborazziDebug

# Verify screenshots match goldens (CI)
./gradlew :app:verifyRoborazziDebug
```

### Adding a new screen

1. Add an `object` to `Screen.kt` with its route string.
2. Add a `composable(Screen.NewScreen.route) { ... }` block in `AppNavigation.kt`.
3. If the screen needs DI objects, expose them through `ShellifyApplication` or pass them down from the `NavHost` lambda.

## Dependencies

### What `:app` depends on

Versions are in `gradle/libs.versions.toml`.

| Category | Modules |
|---|---|
| Core | `:core:domain`, `:core:crypto`, `:core:security`, `:core:locale`, `:core:ui`, `:core:database`, `:core:engine`, `:core:isolation`, `:core:iconpack`, `:core:pwa`, `:core:shortcut`, `:core:deeplink`, `:core:translate`, `:core:theme`, `:core:backup`, `:core:recovery`, `:core:navigation` |
| Feature | `:feature:home`, `:feature:add`, `:feature:category`, `:feature:settings`, `:feature:onboarding`, `:feature:recovery`, `:feature:shortcuts`, `:feature:translate`, `:feature:webview`, `:feature:share`, `:feature:shortcut`, `:feature:link-dispatcher` |
| AndroidX | Compose BOM, Navigation Compose, Lifecycle, Activity Compose, DataStore, Room runtime, AppCompat |
| Image | Coil + SVG extension |
| Async | Kotlinx Coroutines |

### What depends on `:app`

Nothing; it is the root of the dependency graph.

### Adding a new dependency

Add the version to `gradle/libs.versions.toml` under `[versions]`, declare the library under `[libraries]`, then reference it in `app/build.gradle.kts`:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(libs.my.new.library)
}
```

## Mermaid Diagram

```mermaid
graph TD
    A[ShellifyApplication.onCreate] --> B[CryptoManager]
    B --> C[AppDatabase\nSQLCipher-encrypted]
    C --> D[WebAppRepositoryImpl]
    C --> E[CategoryRepositoryImpl]
    D --> F[GetWebAppsUseCase\nSaveWebAppUseCase\nDeleteWebAppUseCase\n...]
    E --> G[GetCategoriesUseCase\nSaveCategoryUseCase\n...]
    B --> H[IsolationManager\nper-app cookie jars]
    B --> I[PasswordManager\npassword hash + attempts]
    A --> J[ThemeManager\nDataStore-backed]
    A --> K[GeckoEngineManager\nGeckoView runtime]
    A --> L[BackupManager\ndepends on DB + Isolation\n+ Theme + Password]
    A --> M[SimpleIconsManager\nSimple Icons CDN cache]
    A --> N[PwaAnalyzer\nPWA manifest parser]
    A --> O[FaviconFetcher\nfavicon + color extraction]

    subgraph "Implements WebViewServiceProvider"
        K
        I
        J
        H
    end
```

## Configuration

| Item | Location | Notes |
|---|---|---|
| Application ID | `app/build.gradle.kts` → `applicationId` | `io.shellify.app` |
| Version name / code | `app/build.gradle.kts` → `defaultConfig` | Taken from git: the code is the number of commits, the name is the latest `v*` tag. Don't set them by hand |
| ProGuard rules | `app/proguard-rules.pro` | Applied in `release` build type only |
| Network security | `res/xml/network_security_config.xml` | Permits cleartext traffic, because Android has no setting per web app. Shellify blocks it itself for every app without **Allow HTTP**, see `core/engine/README.md` |
| Background audio | `AndroidManifest.xml` | `BackgroundAudioService` has the type `mediaPlayback` and needs `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. Google Play asks for a declaration of that use |
| File sharing | `res/xml/file_paths.xml` | Required for backup file export via `FileProvider` |
| Detekt | `config/detekt/detekt.yml` (root) | Applied via `detekt { }` block in `build.gradle.kts` |
| Lint | `config/lint/lint.xml` (root) | Applied via `lint { lintConfig = ... }` |
| Screenshot goldens | `src/test/snapshots/` | Committed to VCS; regenerate with `recordRoborazziDebug` |
