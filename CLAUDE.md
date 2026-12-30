# Shellify: Claude Code Guide

Do not add Co-Authored-By lines to git commits.

**README rule:** Before working in any directory, read its README.md if one exists. When your changes affect a directory, update its README.md to reflect them. When creating a new directory, create a README.md.

Shellify. Wraps websites in isolated WebView containers with per-app ad blocking, biometric lock, and encrypted backup. Local-first, no cloud, no analytics.

---

## Build Commands

```bash
./gradlew assembleDebug          # build debug APK
./gradlew installDebug           # install on connected device
./gradlew testDebugUnitTest      # unit tests (includes Konsist arch checks)
./gradlew verifyRoborazziDebug   # screenshot regression tests
./gradlew recordRoborazziDebug   # regenerate screenshot goldens (after UI changes)
./gradlew detekt                 # static analysis
./gradlew lintDebug              # lint
./gradlew detekt lintDebug testDebugUnitTest  # full local check suite
```

---

## Quality Checks

After making any code change, run all applicable checks. **Always launch them as parallel Bash tool calls in a single message. Never chain them with `&&` or run them sequentially.**

| Check | Command | When to run |
|---|---|---|
| Static analysis | `./gradlew detekt --continue` | Every change |
| Lint | `./gradlew lintDebug --continue` | Every change |
| Unit tests + arch | `./gradlew testDebugUnitTest --continue` | Every change |
| Screenshot regression | `./gradlew verifyRoborazziDebug --continue` | UI changes only |

**Parallel example**: fire all four in one message with separate Bash tool calls:
- Bash: `./gradlew detekt --continue`
- Bash: `./gradlew lintDebug --continue`
- Bash: `./gradlew testDebugUnitTest --continue`
- Bash: `./gradlew verifyRoborazziDebug --continue`  ← skip if no UI touched

If screenshot tests fail after a UI change, regenerate goldens (`./gradlew recordRoborazziDebug --continue`) and commit the updated images alongside the code change.

---

## Architecture

Clean Architecture with strict layer separation enforced at compile time by **Konsist** (`app/src/test/java/io/shellify/app/konsist/ArchitectureTest.kt`).

```
feature:*  →  core:*  →  core:domain
app                       (NavHost, DI wiring, ShellifyApplication)
```

- `feature:*`: Compose screens + ViewModels. May depend on `core:*` infrastructure but never on `core:database` or other `feature:*` modules.
- `core:*`: infrastructure implementations. May depend on `core:domain`; must not depend on `presentation` or `data`.
- `core:domain`: pure Kotlin (models, repository interfaces, use cases). Zero Android deps.

**Hard rules enforced by Konsist (build fails if violated):**
- `feature:*` must not import `core:database` directly
- `feature:*` must not import other `feature:*` modules
- `core:domain` must not have any Android dependencies
- ViewModels must not import `domain.repository` interfaces directly; use use cases instead
- `*UiState` classes must be `data class` and live in `presentation..*`
- `*ViewModel` classes must extend `androidx.lifecycle.ViewModel` and live in `presentation..*`
- Use cases must only import from the domain layer

**Known gap: Konsist does not check Activities.** Activities may import `core.*` infrastructure directly when they own system UI integration (window insets, biometrics, engine lifecycle) that no ViewModel can hold. Keep Activities thin: no business logic, no state mutation; delegate everything to the ViewModel.

**Known compromise: ViewModels may use `core.*` infrastructure directly** (e.g. `IsolationManager`, `PasswordManager`) when no suitable use case exists. Konsist only blocks `domain.repository` imports. Prefer wrapping in a use case for new work.

DI is **manual**, no Hilt/Koin. Dependencies are wired in `ShellifyApplication` and passed down via ViewModel factories (`ViewModelProvider.Factory` inner class on each ViewModel).

### MVVM pattern (all feature modules)

Every screen follows the same structure:

| Piece | Rule |
|---|---|
| `*ViewModel` | Holds all state + business logic. Uses `viewModelScope`, exposes `StateFlow<*UiState>`. One-shot events (navigation, toasts) via `SharedFlow<*Command>`. |
| `*UiState` | Immutable `data class`. Single source of truth the screen observes. |
| `*Command` | Optional `sealed interface` for one-shot side-effects the View must execute (e.g. `NavigateTo`, `Finish`, `LoadUrl`). |
| Screen / Activity | Pure View layer. Observes `uiState`, collects commands, forwards gestures to ViewModel. No coroutine scope of its own; use `lifecycleScope`. No direct data or infrastructure calls. |

`feature/webview` is the exception: it uses `FragmentActivity` (not a Compose screen) because it owns a raw WebView/GeckoView hierarchy and system UI that cannot live in a ViewModel. The same ViewModel + UiState + Command pattern still applies.

---

## Module Layout

```
app/           → ShellifyApplication, MainActivity, NavHost, DI wiring
build-logic/   → Gradle convention plugins (no boilerplate in modules)
core/domain    → Models, repository interfaces, use cases (pure Kotlin)
core/database  → Room + SQLCipher, DAOs, entities, migrations
core/crypto    → AES-256-GCM, Argon2id, PBKDF2
core/security  → Android Keystore, biometrics, password management
core/backup    → Encrypted .pwab backup/restore
core/engine    → WebView abstraction + GeckoView integration + ad-block
core/isolation → Per-app cookie and profile isolation
core/pwa       → PWA manifest parser, favicon/icon fetching
core/translate → In-page translation (Google Translate JS injection)
core/theme     → DataStore-backed Material You theming
core/ui        → Shared Compose components, design system
feature/home   → App list, search, categories
feature/add    → Add/edit PWA form
feature/webview → WebView activity
feature/settings → Per-app and global settings
feature/onboarding → First-run flow
```

### Adding new code

| What | Where |
|---|---|
| New feature screen | `feature/<name>/src/main/java/io/shellify/feature/<name>/` |
| New use case | `core/domain/src/main/java/io/shellify/app/domain/usecase/` |
| New domain model | `core/domain/src/main/java/io/shellify/app/domain/model/` |
| New infrastructure | `core/<name>/` with `shellify.android.library` plugin |
| Shared UI component | `core/ui/src/main/java/io/shellify/app/core/ui/` |
| Feature-local strings | `feature/<name>/src/main/res/values/strings.xml` |
| Shared UI strings | `core/ui/src/main/res/values/strings.xml` |
| Colors | `core/ui/src/main/java/io/shellify/app/presentation/theme/Color.kt` |
| Spacing / sizes | `core/ui/src/main/java/io/shellify/app/presentation/theme/Dimens.kt` |
| Typography / text sizes | `core/ui/src/main/java/io/shellify/app/presentation/theme/Theme.kt` (Typography object) |

---

## Convention Plugins

Always use the appropriate plugin. Never configure SDK versions or JVM target manually.

```kotlin
plugins { id("shellify.android.library") }          // Android library
plugins { id("shellify.android.library"); id("shellify.compose") }  // + Compose
plugins { id("shellify.jvm.library") }              // pure Kotlin
plugins { id("shellify.android.library"); id("shellify.ksp") }      // + Room/KSP
```

App module only: `shellify.android.application`

---

## Naming Conventions

| Thing | Convention |
|---|---|
| Classes, composables | `PascalCase` |
| Functions, variables | `camelCase` |
| Constants, enum entries | `SCREAMING_SNAKE_CASE` |
| Boolean properties | Must start with `is`, `has`, `can`, `should`, `show`, `enable`, `disable`, etc. |
| ViewModels | `*ViewModel` |
| UI state classes | `*UiState` (must be `data class`) |
| Use cases | `*UseCase` (must have single `operator fun invoke()`) |
| Repository interfaces | `*Repository` |
| Repository impls | `*RepositoryImpl` |
| Room entities | `*Entity` |
| Mappers | `*Mapper` |
| Root package | `io.shellify.app` |

---

## Code Style

- **Max line length:** 140 characters
- **Max function length:** 60 lines (`@Composable` exempt)
- **Max complexity:** 15 (cyclomatic and cognitive)
- **Max parameters:** 8 (`@Composable` exempt)
- **Indentation:** 4 spaces, no tabs
- **No semicolons**
- **No wildcard imports** (except `androidx.compose.material3.*`, `androidx.compose.material.icons.*`, `java.util.*`)
- **No fully-qualified class names in code**: always use a top-level import; `io.shellify.app.domain.model.Foo` as a type reference inside a function body or signature is forbidden
- **No `System.out.*` or `.printStackTrace()`**: use Logcat
- **No `java.lang.Math`**: use `kotlin.math`
- **No `java.util.stream.*`**: use Kotlin collections
- **No hardcoded user-visible strings**: all translatable text must go in `strings.xml` (feature-local or `core/ui`); never inline string literals in Composables or Activities
- **Keep locale files in sync**: whenever strings are added to `strings.xml`, add the corresponding translations to every locale file (`app/src/main/res/values-fr/strings.xml`, `app/src/main/res/values-ar/strings.xml`)
- **No hardcoded colors**: use tokens from `Color.kt` via `MaterialTheme.colorScheme`; never use `Color(0xFF…)` inline
- **No hardcoded dimensions**: spacing, padding, icon sizes, and corner radii must be defined in `Dimens.kt`; never use raw `dp`/`sp` literals outside that file
- **No hardcoded text sizes**: define in `Theme.kt` Typography and reference via `MaterialTheme.typography`
- **No em dashes (U+2014)** anywhere: code, comments, UI strings in every language, docs, commit messages. Use a comma, colon, full stop or parentheses
- **Comments explain *why*, not *what*.** Self-documenting code is expected.
- `FIXME`, `HACK`, `STOPSHIP` are forbidden (detekt will fail).

Suppress a rule inline when justified:
```kotlin
@Suppress("MagicNumber")
val timeout = 5000
```

---

## Testing

- **Unit tests:** JUnit 4 + MockK, required for all use cases, mappers, and utilities
- **Instrumented tests:** ALL live in `app/src/androidTest/`, never in feature modules
- **No hardcoded strings in instrumented tests**: always resolve via `context.getString(R.string.*)`; if no resource exists yet, add it (and its translations) before writing the test
- **Compose UI tests:** Required for new screens (at least one Roborazzi screenshot test)
- **Architecture tests:** Konsist: runs automatically with `testDebugUnitTest`; do not suppress failures
- **DB tests:** Room in-memory database via `MigrationTestHelper`

After any UI change:
```bash
./gradlew recordRoborazziDebug   # update goldens
```
Commit the updated golden images alongside the code change.

### GSD Nyquist Validation: Test Generation

When generating tests to verify phase requirements, always produce **all three** of the following where applicable:

| Type | Location | Command |
|------|----------|---------|
| Unit tests | `<module>/src/test/java/…` | `./gradlew testDebugUnitTest --continue` |
| Screenshot tests | `<module>/src/test/java/…` (Roborazzi) | `./gradlew verifyRoborazziDebug --continue` |
| Android instrumented tests | `app/src/androidTest/java/…` | `./gradlew connectedDebugAndroidTest --continue` |

Rules:
- Unit tests use **JUnit 4 + MockK**. Place in the same module as the code under test.
- Screenshot tests use **Roborazzi** (`@RoborazziTest`, `captureRoboImage`). After generating, record goldens with `./gradlew recordRoborazziDebug --continue` and commit the images.
- Instrumented tests use **androidx.test + Espresso / Compose UI Test**. All live in `app/src/androidTest/` regardless of which feature module is tested.
- Never write hardcoded strings in instrumented tests: resolve via `context.getString(R.string.*)`.
- If a string resource does not exist yet, create it (and its translations) before writing the test.

---

## Commit Convention

Format: `<type>(<scope>): <description>`

Scope = module name: `feat(feature:add): ...`, `fix(core:isolation): ...`

**Never use phase numbers or phase names as the scope.** Use the affected module instead (e.g. `feat(core:deeplink):` not `feat(phase-01):`). For squash commits spanning multiple modules, omit the scope entirely: `feat: ...`.

Types: `feat`, `fix`, `perf`, `refactor`, `test`, `docs`, `ci`, `build`, `chore`, `revert`

Changelog is auto-generated from commits on `v*` tag push via git-cliff.

---

## Known Gotchas

**Database schema migrations**: `AppDatabase.kt` declares `version = 9` with `exportSchema = true`. Schema JSON baselines live in `core/database/schemas/` (`1.json` … `9.json`) and `runMigrationsAndValidate` checks against them. Any schema bump requires: (1) a new `MIGRATION_<n>_<n+1>` object in `Migrations.kt`, (2) registration in `AppDatabase.buildDatabase` via `.addMigrations(...)`, (3) a build to generate the new `<n+1>.json` (commit it), and (4) a migration test; unit (`Migration<n>To<n+1>Test` in `src/test`, asserting SQL) plus instrumented (`src/androidTest`, end-to-end via `MigrationTestHelper`).

**GeckoView Gradle dependency is arm64-only**: `libs.versions.toml` declares only `geckoview-arm64-v8a` for the compile-time API. At runtime, `GeckoEngineManager` detects `Build.SUPPORTED_ABIS` and downloads the correct ABI artifact (arm64-v8a, armeabi-v7a, x86_64, x86). Native `.so` files are excluded from the APK and downloaded on demand. Do not add a bundled non-arm64 geckoview dependency without updating the download and preload logic.

**`AppNavigation.kt` is monolithic**: the single `NavHost` composable is 452 lines with a suppressed complexity warning. Adding new routes here is fine; refactoring it is a separate task.

**`GlobalSettingsScreen.kt` (2,222 lines) and `OnboardingScreen.kt` (1,989 lines)**: known large files. When editing, target the specific section; do not reorganize the whole file unless that's the explicit task.

**Four independent `OkHttpClient` instances**: `FaviconFetcher`, `SimpleIconsManager`, `GeckoEngineManager`, and `PwaAnalyzer` each create their own client with separate connection pools and timeouts. Do not add a fifth; if adding networking, reuse one of the existing clients until a shared `core:network` module is created. See `.planning/codebase/CONCERNS.md`.

**Third-party cookies are globally enabled**: `WebViewManager` sets `setAcceptThirdPartyCookies(webView, true)` for all apps. This is a known trade-off for OAuth/SSO flows; do not change it without a per-app toggle. See `.planning/codebase/CONCERNS.md`.

**Lint `abortOnError = false`**: lint issues never fail the build. Do not rely on lint to catch regressions; use detekt and Konsist instead.

---

## Key Files

| File | Purpose |
|---|---|
| `app/src/main/java/io/shellify/app/ShellifyApplication.kt` | DI wiring root |
| `app/src/main/java/io/shellify/app/presentation/navigation/AppNavigation.kt` | NavHost and all routes |
| `core/domain/src/main/java/io/shellify/app/domain/model/WebApp.kt` | Primary domain model |
| `core/database/src/main/java/io/shellify/app/data/local/AppDatabase.kt` | Room DB; check version before any migration |
| `gradle/libs.versions.toml` | All dependency versions: always update here, not in module build files |
| `config/detekt/detekt.yml` | Detekt rules |
| `config/lint/lint.xml` | Lint rules |
| `build-logic/src/main/kotlin/` | Convention plugin sources |
