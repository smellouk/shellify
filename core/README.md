# core

> Infrastructure and domain modules: the foundation of Shellify's Clean Architecture

## Overview

The `core/` directory contains **18 modules** split into two conceptual layers:

- **Domain layer** (`core:domain`): pure Kotlin, no Android dependencies, defines all entities, repository interfaces, and use cases.
- **Infrastructure layer** (the remaining 17 modules): Android library modules that implement the domain interfaces, provide platform services, and expose UI primitives.

| Module | Responsibility |
|---|---|
| `domain` | Entities, repository interfaces, use cases: the app's pure business logic |
| `database` | Room + SQLCipher encrypted persistence |
| `crypto` | AES-256-GCM encryption via Android Keystore |
| `security` | Password hashing, biometric auth, per-app lock state |
| `backup` | Export / import encrypted backups |
| `deeplink` | Deep-link parsing, validation, and confirmation flow |
| `engine` | WebView / GeckoView engine abstraction |
| `iconpack` | Icon pack resolution and rendering |
| `isolation` | Per-app cookie/storage isolation |
| `locale` | Locale switching and i18n utilities |
| `navigation` | Intent factory interfaces, so that features can open each other without depending on each other |
| `pwa` | PWA manifest fetching and parsing |
| `recovery` | Notices that the app crashes at every start, finds the cause and repairs it |
| `shortcut` | Android home-screen shortcut management |
| `theme` | Dynamic theming, color extraction, dark/light mode |
| `translate` | Empty at the moment; translation lives in `webbridge` |
| `ui` | Shared Compose components, design tokens, theming wrappers |
| `webbridge` | JavaScript that is injected into pages: translation, notifications and more |

## Purpose

All application logic that is **not feature-specific** lives here. Features depend on `core:domain` for models and use cases and may use other `core:*` modules, but never `core:database`. The instances they work with are created in `ShellifyApplication` and passed to them.

## Dependency Rule

```
core:* (infrastructure) → core:domain
feature:* → core:* (except core:database)
app → core:* (wires DI)
```

`core:domain` is the **sole** pure-Kotlin module (`shellify.jvm.library` convention plugin). All other core modules use the `shellify.android.library` convention plugin.

## Usage

### Adding a new core module

1. Create a directory under `core/`.
2. Add a `build.gradle.kts` with the `shellify.android.library` convention plugin.
3. Register it in the root `settings.gradle.kts`:
   ```kotlin
   include(":core:my-module")
   ```
4. Define any new domain contracts (interfaces, models) in `core:domain` first.
5. Implement those contracts in the new module; create the instance in `ShellifyApplication` and pass it to the ViewModel factories that need it. There is no DI framework.

### Adding a dependency on an existing core module

In a feature or app module's `build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":core:domain"))   // always safe from features
    // other core modules are allowed, except core:database
}
```

## Mermaid Diagram

```mermaid
graph TD
    backup --> domain
    crypto --> domain
    database --> domain
    database --> crypto
    deeplink --> domain
    engine --> domain
    iconpack --> domain
    isolation --> domain
    isolation --> crypto
    locale --> domain
    pwa --> domain
    recovery --> domain
    recovery --> backup
    recovery --> engine
    security --> domain
    security --> crypto
    shortcut --> domain
    theme --> domain
    translate --> domain
    ui --> domain
```

## Configuration

Each infrastructure module is wired at the `:app` level by hand in `ShellifyApplication`. No configuration is needed inside `core/` itself: convention plugins handle compilation settings, lint, and test setup uniformly across all modules.
