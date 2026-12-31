# Requirements: Shellify

**Defined:** 2026-05-15
**Core Value:** Each PWA runs in its own isolated, locked, privacy-hardened container: native-app convenience without sacrificing control over data or identity.

## v1 Requirements

### Integration

- [ ] **INTG-01**: User can open any HTTP/HTTPS link from another app in Shellify via the Android "Open with" chooser
- [x] **INTG-02**: When the incoming URL's domain matches exactly one installed PWA, Shellify opens that PWA directly without prompting
- [x] **INTG-03**: When the incoming URL matches multiple PWAs, user sees a bottom-sheet chooser to select which PWA to open
- [ ] **INTG-04**: When the incoming URL matches no installed PWA, user is offered "Add as new app" or "Open temporarily" (ephemeral session)
- [x] **INTG-05**: User can share a URL from another app directly into Shellify via the Android share sheet (ACTION_SEND text/plain)
- [x] **INTG-06**: App handles `shellify://open?url=Y` deep link to open a specific PWA at a given URL
- [x] **INTG-07**: `shellify://open` links respect the target PWA's lock setting (biometric/password gate before navigation)
- [ ] **INTG-08**: User can share a "link to this app" (`shellify://open?url=Y`) from within the WebView toolbar
- [x] **INTG-09**: `https://shellify.app/add` and `https://shellify.app/open` links open directly in the app via verified Android App Links (no browser prompt)

### Privacy

- [ ] **PRIV-01**: User can enable stealth mode per app to disguise its icon and name in the Android recents screen
- [ ] **PRIV-02**: User can enable per-app cookie auto-wipe so all session data is cleared when the PWA is closed
- [x] **PRIV-03**: User can open any PWA in an incognito session (ephemeral profile, no persistence after close)
- [x] **PRIV-04**: User can trigger a panic button that immediately wipes all Shellify app data with a single gesture
- [x] **PRIV-05**: User can enable per-app tracker blocking (known tracker domains blocked beyond ad rules)

### Tor

- [x] **TOR-01**: User can enable per-app Tor routing (available only when GeckoView engine is selected for that app)
- [x] **TOR-02**: When Tor mode is active, the app routes all traffic through a local SOCKS5 proxy backed by the Tor daemon (tor-android)
- [x] **TOR-03**: User can add `.onion` URLs as PWAs and open them when Tor mode is active
- [x] **TOR-04**: User sees a loading indicator during Tor circuit establishment on first connection (~5–10s)
- [x] **TOR-05**: Tor toggle is visibly disabled in per-app settings when the system WebView engine is selected

### Productivity

- [ ] **PROD-01**: User can write custom JavaScript that is injected into every page load for a given PWA
- [ ] **PROD-02**: User can write custom CSS that is applied to every page for a given PWA
- [x] **PROD-03**: User can enable forced dark mode per PWA (CSS color inversion for sites without native dark support)
- [x] **PROD-04**: User can set a custom font size scale per PWA (text zoom override)
- [x] **PROD-05**: User can download files encountered while browsing a PWA (download manager integration)

### Analytics

- [ ] **ANLT-01**: App automatically records session start/end timestamps for each PWA (on-device only, no telemetry)
- [ ] **ANLT-02**: App tracks launch count and last-used timestamp per PWA
- [ ] **ANLT-03**: App tracks ads-blocked count per session and accumulates a lifetime total per PWA
- [ ] **ANLT-04**: User can view a global Insights screen: top 5 apps by time, total time today / this week, total ads blocked
- [ ] **ANLT-05**: User can view per-app usage stats: launch count, time spent (today / this week / all-time), ads blocked, 7-day spark-line
- [ ] **ANLT-06**: User can clear all usage statistics from Global Settings → Privacy
- [ ] **ANLT-07**: User can disable usage tracking entirely from Global Settings → Privacy (skips session recording)

### Platform

- [ ] **PLAT-01**: User can set Shellify as the default Android home screen launcher (HOME intent-filter)
- [ ] **PLAT-02**: Shellify launcher displays the PWA grid with categories, reusing existing HomeScreen composables
- [ ] **PLAT-03**: User can swipe up from the Shellify launcher to open a native Android app drawer
- [ ] **PLAT-04**: Shellify launcher renders the system wallpaper behind the PWA grid
- [ ] **PLAT-05**: Per-app lock (biometric/password) is enforced when launching PWAs from the Shellify launcher
- [ ] **PLAT-06**: User can add a 4×2 Shellify widget to the Android home screen showing pinned PWA icons as tappable shortcuts

### Discovery

- [ ] **DISC-01**: User can browse a curated list of known PWAs within the app (PWA directory)
- [ ] **DISC-02**: Tapping a PWA directory entry auto-populates the add-app form with URL, name, and icon
- [ ] **DISC-03**: User can search / filter the PWA directory by name or category

### Notifications

- [ ] **NOTF-01**: PWAs can request and receive Web Push notifications via the GeckoView service worker bridge (GeckoView engine only)
- [x] **NOTF-02**: Push notifications from PWAs appear as standard Android notifications, one channel per app
- [x] **NOTF-03**: User can manage per-PWA notification permission (allow / block) from the app's settings
- [x] **NOTF-04**: User can configure per-app notification DND hours to suppress notifications during a configurable time window

### Background audio

- [ ] **BGA-01**: User can turn on background audio per app; it is off by default
- [ ] **BGA-02**: Audio of such an app keeps playing with the screen off or behind another app, on both engines
- [ ] **BGA-03**: A notification and headset buttons offer play, pause and stop, and previous and next where the page supports them
- [ ] **BGA-04**: Playback pauses for calls, other players and unplugged headphones
- [ ] **BGA-05**: The notification shows no name, title or icon of locked, incognito and Tor apps, and is hidden on the lock screen for them
- [ ] **BGA-06**: A tap on the notification opens the right app and does not bypass its lock
- [ ] **BGA-07**: Playback ends when the app is closed, swiped away, deleted or its data is cleared
- [ ] **BGA-08**: Playback works within the limits of Android 12 and later for foreground services and their types

## v2 Requirements

### Cloud & Sync

- **SYNC-01**: User can sync `.pwab` backup files to Google Drive
- **SYNC-02**: User can sync `.pwab` backup files to a custom WebDAV endpoint
- **SYNC-03**: WorkManager backup job can upload automatically to the configured cloud target

### Organization

- **ORG-01**: User can assign multiple tags to a PWA (many-to-many, in addition to single category)
- **ORG-02**: User can filter the home screen by tag

### Security

- **SEC-01**: User can autofill saved credentials into a PWA (password manager integration with Android Autofill)

### Browser UX

- [x] **BRWS-01**: User can enter reader mode to strip page clutter for a distraction-free reading experience (Phase 17)

## Out of Scope

| Feature | Reason |
|---------|--------|
| External analytics / telemetry | Privacy principle: all data stays on-device, no network calls |
| Cloud backup (v1) | Requires server infrastructure; deferred to v2 |
| Password manager autofill | High security and UX complexity; deferred post-privacy hardening |
| Floating bubble launcher overlay | OS restrictions make reliable overlays complex; deferred |

## Traceability

| Requirement | Phase | Status |
|-------------|-------|--------|
| INTG-01 | Phase 1 | Not done: only through the share sheet |
| INTG-02 | Phase 1 | Done |
| INTG-03 | Phase 1 | Done |
| INTG-04 | Phase 1 | Partly done: no "Open temporarily" |
| INTG-05 | Phase 1 | Done |
| INTG-06 | Phase 1 | Done |
| INTG-07 | Phase 1 | Done |
| INTG-08 | Phase 1 | Partly done: only from the home screen |
| INTG-09 | Phase 1 | Done |
| PRIV-01 | Phase 2 | Not done: only stored |
| PRIV-02 | Phase 2 | Not done: only stored |
| PRIV-03 | Phase 2 | Done |
| PRIV-04 | Phase 2 | Done |
| PRIV-05 | Phase 2 | Done |
| TOR-01 | Phase 2 | Done |
| TOR-02 | Phase 2 | Done |
| TOR-03 | Phase 2 | Done |
| TOR-04 | Phase 2 | Done |
| TOR-05 | Phase 2 | Done |
| PROD-01 | Phase 3 | Pending |
| PROD-02 | Phase 3 | Pending |
| PROD-03 | Phase 3 | Complete |
| PROD-04 | Phase 3 | Complete |
| PROD-05 | Phase 3 | Done |
| ANLT-01 | Phase 3 | Pending |
| ANLT-02 | Phase 3 | Pending |
| ANLT-03 | Phase 3 | Pending |
| ANLT-04 | Phase 3 | Pending |
| ANLT-05 | Phase 3 | Pending |
| ANLT-06 | Phase 3 | Pending |
| ANLT-07 | Phase 3 | Pending |
| PLAT-01 | Phase 4 | Pending |
| PLAT-02 | Phase 4 | Pending |
| PLAT-03 | Phase 4 | Pending |
| PLAT-04 | Phase 4 | Pending |
| PLAT-05 | Phase 4 | Pending |
| PLAT-06 | Phase 4 | Pending |
| DISC-01 | Phase 4 | Pending |
| DISC-02 | Phase 4 | Pending |
| DISC-03 | Phase 4 | Pending |
| NOTF-01 | Phase 6 | Partly done: no push server connection |
| NOTF-02 | Phase 6 | Done |
| NOTF-03 | Phase 6 | Done |
| NOTF-04 | Phase 6 | Done |
| BGA-01 | Phase 7 | Built, not tested on a phone |
| BGA-02 | Phase 7 | Built, not tested on a phone |
| BGA-03 | Phase 7 | Built, not tested on a phone |
| BGA-04 | Phase 7 | Built, not tested on a phone |
| BGA-05 | Phase 7 | Built, not tested on a phone |
| BGA-06 | Phase 7 | Built, not tested on a phone |
| BGA-07 | Phase 7 | Built, not tested on a phone |
| BGA-08 | Phase 7 | Built, not tested on a phone |

**Coverage:**
- v1 requirements: 52 total (18 done, 3 partly done, 8 built but not tested on a phone)
- Mapped to phases: 52
- Unmapped: 0 ✓

---
*Requirements defined: 2026-05-15*
*Last updated: 2026-12-30: checked against the code of 1.5.0*
