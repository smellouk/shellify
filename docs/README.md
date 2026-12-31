# docs

> Static assets and legal documents: the website, the demo animation and the legally binding privacy policy and terms of service.

## Overview

The `docs/` directory holds non-code assets that are referenced from the root `README.md`, the website, and the in-app Settings > About screen.

Key files:

- `demo.gif`: Animated walkthrough of the Shellify UI; embedded in the root `README.md` near the top
- `assets/app-screenshot-light.png`, `assets/app-screenshot-dark.png`: Home screen in both themes, used by the website and the root `README.md`
- `tools.html`: Developer tools, a page to test features by hand inside Shellify; its tools are listed in the root `README.md`
- `tools-light.html`: A page without a dark theme, opened from the Display tool of the developer tools; it must never get one
- `legal/privacy.md`: Privacy policy; describes Shellify's local-first data handling, lists every outbound network call, and declares that no personal data is collected or transmitted to Shellify-owned infrastructure
- `legal/terms.md`: Terms of service; acceptable-use rules and liability disclaimers

Store texts and store images are in [`fastlane/`](../fastlane/README.md).

## Purpose

Keeping legal documents in version control alongside source code means:

1. Every change to the privacy policy or terms is tracked in git with a commit message and author, providing an audit trail.
2. The documents are always in sync with the code that implements the described behaviour (e.g., when a new network call is added, the developer updates `privacy.md` in the same PR).
3. The in-app `LicensesScreen` (Settings > About) deep-links to these files by their canonical URL, so the app never needs to bundle a copy separately.

The privacy policy is particularly important because Shellify explicitly makes a **local-first** promise: no backend, no accounts, no analytics. The document lists every exception to that rule with precision.

## Usage

### Updating the privacy policy or terms

Edit the relevant Markdown file directly:

```bash
# Open in your editor
$EDITOR docs/legal/privacy.md
```

Commit the change with a message that explains *what* changed and *why* (e.g., "privacy: add Simple Icons CDN to network request table"). The root `README.md` and the in-app About screen link to the canonical file on the default branch. No other files need updating.

### Updating the demo GIF

Replace `docs/demo.gif` with the new recording. Keep the filename identical so all existing references continue to work. Recommended recording settings: device frame visible, 30 fps, < 5 MB, 1080p or lower.

### Referencing legal docs from code

The `LicensesScreen` composable in `:feature:settings` opens these files via an in-app WebView pointed at their raw GitHub URL. If the repository URL changes, update that constant in the feature module; the files themselves do not need to move.

## Dependencies

`docs/` has no build-time dependencies. It is not referenced by any `build.gradle.kts` file. References to `docs/` content:

| Reference | Location |
|---|---|
| `demo.gif` embed | Root `README.md` |
| `privacy.md` URL | `LicensesScreen.kt` in `:feature:settings` |
| `terms.md` URL | `LicensesScreen.kt` in `:feature:settings` |
| Both legal docs | Root `README.md` footer links |

## Mermaid Diagram

```mermaid
graph TD
    DOCS["docs/"]

    DOCS --> GIF["demo.gif\nAnimated UI walkthrough"]
    DOCS --> LEGAL["legal/"]
    LEGAL --> PRIV["privacy.md\nLocal-first declaration\nEvery outbound network call\nNo analytics / accounts"]
    LEGAL --> TERMS["terms.md\nAcceptable-use rules\nLiability disclaimer"]

    GIF --> ROOT["Root README.md\ndemo"]

    PRIV --> ABOUT["App: Settings > About\nLicensesScreen deep-link"]
    TERMS --> ABOUT

    PRIV --> ROOT2["Root README.md\nlegal footer links"]
    TERMS --> ROOT2
```

## Configuration

No build configuration is required for this directory. All files are plain Markdown or GIF assets served statically via the git repository.

### Network calls documented in privacy.md

The privacy policy lists the outbound destinations the app may contact. Any new network call added to the codebase must be added to the table in `privacy.md` in the same pull request:

| Purpose | Destination |
|---|---|
| Fetch app icon | Chosen domain + `google.com/s2/favicons` (fallback) |
| Detect PWA manifest | Chosen domain |
| Download icon library and single brand icons | `cdn.jsdelivr.net` (Simple Icons) |
| Download Gecko engine (user-initiated) | `maven.mozilla.org` |
| In-page translation (if enabled by user) | `translate.googleapis.com` |
| Tracker lists and engine settings of GeckoView | `shavar.services.mozilla.com`, `*.cdn.mozilla.net`, `firefox.settings.services.mozilla.com`, `detectportal.firefox.com` |
| Install or update an ad blocker add-on for GeckoView (user-initiated) | `addons.mozilla.org`, `versioncheck.addons.mozilla.org` |
| Filter lists of that add-on (if installed and in use) | Servers of the add-on's project and of the list authors |
| Tor routing (if enabled for a web app) | Tor network |
| Custom proxy (if set for a web app) | The proxy the user enters |
| Web content | Any site the user opens (governed by that site) |
