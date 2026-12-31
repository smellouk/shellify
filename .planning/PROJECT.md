# Shellify

## What This Is

Shellify wraps websites in isolated WebView containers with per-app ad blocking, biometric lock, and encrypted backup. It is a local-first Android app (no cloud, no analytics, no account required) that turns any web service into a native-feeling, sandboxed app. The target user values privacy, control, and clean separation between web services.

## Core Value

Each PWA runs in its own isolated, locked, privacy-hardened container: users get native-app convenience without sacrificing control over their data or identity.

## Requirements

### Validated

- ✓ Add, edit, and delete PWA shortcuts with custom icons and names: existing
- ✓ Per-app isolated WebView session (cookie/profile isolation): existing
- ✓ Per-app and global ad blocking via rule engine: existing
- ✓ Per-app biometric and password lock: existing
- ✓ Encrypted `.pwab` backup and restore (WorkManager-scheduled): existing
- ✓ GeckoView engine alternative to system WebView: existing
- ✓ In-page Google Translate bridge via JS injection: existing
- ✓ Category organization for PWAs: existing
- ✓ Launcher shortcuts and shortcut trampoline activity: existing
- ✓ QR code and `shellify://add` deep link for sharing PWA configs: existing
- ✓ Material You dynamic theming: existing
- ✓ First-run onboarding flow: existing
- ✓ Web integration: share links from any app to Shellify, domain-matched PWA routing; Phase 1
- ✓ `shellify://open` deep link and HTTPS App Links verification: Phase 1
- ✓ Privacy hardening: incognito sessions, panic button, tracker blocking; Phase 2
- ✓ Tor / .onion routing via GeckoView SOCKS5 proxy per app: Phase 2
- ✓ PWA notification handling (per-app permission, DND, history): Phase 6
- ✓ Swipe-to-refresh with per-app toggle and PWA theme tint: Phase 8
- ✓ Reading mode via Readability.js injection (distraction-free article view): Phase 17
- ✓ Network request log (per-session domain list, 30-day history, blocked-domain highlighting): Phase 22
- ✓ Downloads on both engines, with progress in a notification: 1.5.0
- ✓ Passkeys and client certificates (mTLS): 1.5.0
- ✓ Shared sign-ins between the apps of a category: 1.5.0
- ✓ Choice of ad blockers and custom rules: 1.5.0
- ✓ Recovery screen after repeated crashes: 1.5.0
- ✓ Sign-ins in encrypted backups: 1.5.0
- ✓ GeckoView downloaded on demand, one APK per processor type: 1.5.0

### Active

- [ ] Allow HTTP per app, off by default: 1.6.0
- [ ] Open in browser, and share the plain website address from the home screen: 1.6.0
- [ ] Notifications close and update when the website does so: 1.6.0
- [ ] Background audio playback for media PWAs: 1.6.0
- [ ] Text size and dark mode per app: 1.6.0
- [ ] Picture-in-picture for full screen video: 1.6.0
- [ ] Stealth mode and cookie auto-wipe: stored in the database, no setting and no effect yet
- [ ] "Open with" Shellify for general web links
- [ ] Productivity layer: per-app custom JS/CSS injection
- [ ] On-device analytics: session tracking, usage insights, ads-blocked stats
- [ ] Launcher mode: Shellify as Android home screen with native app drawer
- [ ] Home screen widget (4×2 PWA icon grid)
- [ ] PWA directory: browse and one-tap install curated web apps
- [x] Per-app custom proxy (SOCKS5/HTTP beyond global Tor option): 1.6.0
- [ ] Usage limits per app with soft block screen
- [ ] Find in page: in-page text search from control center: 1.6.0
- [ ] App shortcuts: Android long-press shortcuts per PWA
- [ ] Browser fingerprint ghosting: per-app UA/canvas/WebGL spoofing

### Out of Scope

- Cloud-side analytics / telemetry: privacy principle: all data stays on-device
- Cloud backup / WebDAV sync: deferred; backup infrastructure is complete but cloud target adds server dependency
- Tags (many-to-many labeling): categories cover v1 needs; tags add schema complexity without proportional value
- Password manager (autofill): high security complexity; deferred post-Tor/privacy hardening

## Context

- Clean Architecture + MVVM; manual DI via `ShellifyApplication`; no Hilt/Koin
- Kotlin + Jetpack Compose + Room (SQLCipher) + GeckoView (downloaded at runtime for arm64-v8a, armeabi-v7a, x86_64 and x86)
- 31 modules: `:app`, `:core:*` (18 modules), `:feature:*` (12 modules)
- `AppDatabase` is at `version = 11` with `exportSchema = true`; schemas `1.json` to `11.json` are committed. Every schema change needs a migration, the new schema file and migration tests
- The compile-time GeckoView dependency is arm64-only; `GeckoEngineManager` picks the right processor type at runtime
- `AppNavigation.kt` is 452 lines with suppressed complexity; add routes here, do not refactor
- Four independent `OkHttpClient` instances exist; do not add a fifth; reuse existing clients
- Third-party cookies globally enabled for OAuth/SSO; do not change without per-app toggle

## Constraints

- **Platform**: Android minSdk 26: all new features must support Android 8.0+
- **Engine**: GeckoView-dependent features (Tor, background notifications) require the GeckoView engine to be installed and selected
- **Privacy**: No external network calls for analytics, no cloud storage of user data
- **Architecture**: Konsist enforces layer separation at build time; `feature:*` must not import `core:database` or other features
- **DB migrations**: Every schema change requires explicit `Migration` objects; keep `exportSchema` on

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Local-first, no cloud | Privacy is the product's core identity | ✓ Good |
| Manual DI over Hilt/Koin | Simpler dependency graph for a single-developer project | Pending |
| GeckoView downloaded on demand | Supports four processor types without a larger APK; replaces the earlier arm64-only decision | ✓ Good |
| YOLO mode for GSD | Project is well-understood; fast iteration preferred over checkpoints | Pending |
| Coarse phase granularity | 4 broad phases cover the full feature backlog without over-slicing | Pending |
| Reading mode as transient UiState only | No DB migration, no WebApp field: activation lives in ViewModel only and resets on navigation | ✓ Good |
| Readability.js bundled as build-time asset | Never fetched at runtime: keeps reading mode fully offline and avoids network latency on activation | ✓ Good |
| WebViewControlCenterSheet must be self-contained (Column wrapper) | Composable emits items directly; without a Column it relies on the caller's layout scope: making it fragile and wrong in Roborazzi tests | ✓ Fixed in Phase 17 |

## Evolution

This document evolves at phase transitions and milestone boundaries.

**After each phase transition** (via `/gsd-transition`):
1. Requirements invalidated? → Move to Out of Scope with reason
2. Requirements validated? → Move to Validated with phase reference
3. New requirements emerged? → Add to Active
4. Decisions to log? → Add to Key Decisions
5. "What This Is" still accurate? → Update if drifted

**After each milestone** (via `/gsd-complete-milestone`):
1. Full review of all sections
2. Core Value check: still the right priority?
3. Audit Out of Scope: reasons still valid?
4. Update Context with current state

---
*Last updated: 2026-12-30 after the 1.5.0 release*
