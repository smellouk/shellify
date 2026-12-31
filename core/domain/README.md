# core:domain

> Pure Kotlin business logic: entities, repository contracts, and use cases with zero Android dependencies

## Overview

`core:domain` is the **innermost ring** of Shellify's Clean Architecture. It contains every model, interface, and use case that describes *what the app does*, completely decoupled from Android, Room, or any framework.

- Convention plugin: `shellify.jvm.library`
- Namespace: `io.shellify.app.domain`
- No Android dependencies: compiles to a plain JVM library

## Purpose

Every other module depends on `core:domain`, either to consume its models or to implement its repository interfaces. This keeps the dependency graph acyclic and makes the business rules testable with plain JUnit without Robolectric.

## Key Classes / Files

### Models

| Class | Description |
|---|---|
| `WebApp` | Primary entity: `name`, `url`, `isolationId` (UUID), fullscreen flags, ad-block settings, background audio, text size, page theme, translation config, `LockType`, `UserAgentMode`, theme colors, `EngineType` |
| `PwaManifest` | Parsed PWA manifest: icon list, display mode, colors; `bestIconUrl()` prefers maskable → any → largest |
| `CustomProxy` | Proxy of one app: `ProxyType`, host, port and login. Its `toString` never names the login |
| `Category` | Groups of web apps: `id`, `name`, `color` |
| `WebLinkResult` | Outcome of reading a typed link: `Valid(url)`, `UnsupportedScheme` or `Invalid` |
| `ClientCertificateChoice` | Alias of the client certificate an app uses for a host and port (never the certificate itself) |
| `IconSource` | Sealed class: `Path(path)`, `SvgIcon(data, renderedPath)`, or `null` |

### Enums

| Enum | Values |
|---|---|
| `LockType` | `NONE`, `PASSWORD`, `SYSTEM` |
| `EngineType` | `SYSTEM_WEBVIEW`, `GECKOVIEW` |
| `UserAgentMode` | `DEFAULT` (the engine's own), `CHROME_MOBILE`, `CHROME_DESKTOP`, `SAFARI_MOBILE`; `uaString(chromeVersion)` puts the installed Chrome version in; `WebApp.uaMode == null` follows the global default (`effectiveUaMode`) |
| `TranslateLanguage` | 16 language codes (e.g. `EN`, `FR`, `DE`, `AR`, …) |

### Repository Interfaces

| Interface | Key methods |
|---|---|
| `WebAppRepository` | `getAll(): Flow<List<WebApp>>`, `getById(id)`, `save(webApp)`, `delete(id)` |
| `CategoryRepository` | `getAll(): Flow<List<Category>>`, `save(category)`, `delete(id)` |
| `ClientCertificateRepository` | `getByApp(appId)`, `find(appId, host, port)`, `save(choice)`, `delete(…)`, `deleteByApp(appId)` |

### Use Cases (10+)

`GetWebApps`, `GetWebAppById`, `SaveWebApp`, `UpdateWebApp`, `DeleteAllApps`, `GetCategories`, `SaveCategory`, `DeleteCategory`, and several more: each wrapping a single repository operation to keep features thin.

`UpdateWebAppUseCase` changes single settings of the stored app and keeps the rest. Use it for every change to an existing app, and `SaveWebAppUseCase` only for new ones: a screen may hold a copy from before a proxy or Tor was set, and saving that copy whole would remove it. Reading and saving are one step (`WebAppRepository.update()`). It saves nothing when the app is not stored.

`ObserveWebAppUseCase` follows one stored app. It emits null once the app is deleted, so an open app can stop at once.

`GetClientCertificates`, `FindClientCertificate`, `SaveClientCertificate`, `DeleteClientCertificate` and `ClearClientCertificates` keep the certificate choices per app and site.

`ParseWebLinkUseCase` reads a link typed or pasted by the user. It accepts http and https only and adds https when there is no scheme (http for a bare `.onion` host).

`isPlainHttpBlocked(url, allowHttp)` decides whether an address must not be requested because it would go out unencrypted. Every request made for an app has to ask it, since Android can only allow plain HTTP for all of Shellify. `localhost` and its subdomains, `127.0.0.1`, `10.0.2.2` (the computer behind an emulator) and `.onion` hosts are always allowed; `WebApp.allowHttp` allows the rest for one app.

## Dependencies

```kotlin
// build.gradle.kts (core:domain)
dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json) // PwaManifest parsing
}
```

No Android dependency is permitted here. Any PR adding `android.*` or `androidx.*` imports to this module should be rejected.

## Usage

### Consuming a use case (from a feature ViewModel)

```kotlin
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getWebApps: GetWebApps
) : ViewModel() {
    val apps = getWebApps().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
}
```

### Implementing a repository (in an infrastructure module)

```kotlin
class WebAppRepositoryImpl @Inject constructor(
    private val dao: WebAppDao,
    private val mapper: WebAppMapper
) : WebAppRepository {
    override fun getAll(): Flow<List<WebApp>> =
        dao.getAllAsFlow().map { it.map(mapper::toDomain) }
    // …
}
```

### Adding a new use case

1. Create a class under `usecase/` that takes one or more repository interfaces as constructor parameters.
2. Expose a single `operator fun invoke(…)` (suspend or Flow).
3. Bind it in the Hilt module inside `core:database` or whichever infrastructure module owns the repository.

## Mermaid Diagram

```mermaid
classDiagram
    class WebApp {
        +String name
        +String url
        +UUID isolationId
        +LockType lockType
        +EngineType engineType
        +UserAgentMode? uaMode
        +IconSource? icon
    }
    class PwaManifest {
        +List~Icon~ icons
        +String displayMode
        +String themeColor
        +bestIconUrl() String?
    }
    class Category {
        +String id
        +String name
        +String color
    }
    class IconSource {
        <<sealed>>
    }
    class Path {
        +String path
    }
    class SvgIcon {
        +String data
        +String renderedPath
    }
    IconSource <|-- Path
    IconSource <|-- SvgIcon
    WebApp --> IconSource
    WebApp --> LockType
    WebApp --> EngineType
    WebApp --> UserAgentMode

    class WebAppRepository {
        <<interface>>
        +getAll() Flow
        +getById(id) WebApp?
        +save(webApp)
        +delete(id)
    }
    class CategoryRepository {
        <<interface>>
        +getAll() Flow
        +save(category)
        +delete(id)
    }

    class GetWebApps {
        +invoke() Flow
    }
    class SaveWebApp {
        +invoke(webApp)
    }
    class DeleteAllApps {
        +invoke()
    }

    GetWebApps --> WebAppRepository
    SaveWebApp --> WebAppRepository
    DeleteAllApps --> WebAppRepository
```

## Configuration

No runtime configuration required. To add a new language to `TranslateLanguage`, add the ISO code to the enum and supply the corresponding UI string in all `strings.xml` resource files.
