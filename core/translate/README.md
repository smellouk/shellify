# `core:translate`

> Placeholder for in-page translation. The module has no source files at the moment.

The code lives elsewhere:

| What | Where |
|---|---|
| Script that translates a page | `core/webbridge`, `TranslateBridge.buildScript(targetLang, autoTranslate)` |
| Target languages (18) | `core/domain`, `TranslateLanguage` in `WebApp.kt` |
| Settings screen | `feature/translate` |
| When the script is injected | `feature/webview` |

## How translation works

The script collects the text of the page, sends it in groups to `translate.googleapis.com` from inside the page, and replaces the text in place without a reload. Google detects the source language; only the target language can be chosen. When translation is on for an app, this happens on every page load. It needs an internet connection.

- Namespace: `io.shellify.core.translate`
- Convention plugin: `shellify.android.library`
