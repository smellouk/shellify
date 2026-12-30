# core:webbridge: JS Injection Bridge

Owns all JavaScript injection logic for Shellify: TranslateBridge (in-page translation), NotificationBridge (System WebView notification interception), JsInjector interface. Custom JS/CSS (Phase 9) will also live here.

## Notifications of System WebView

System WebView has no `window.Notification`. `NotificationBridge.buildScript()` adds one:

- `new Notification()` calls `ShellifyBridge.showNotification()` with a tag. If the site chose one, it is the origin and that tag, so a second notification with the same tag replaces the first. Otherwise it is a random id, so the notification stays separate and `close()` still finds it.
- A replacement makes no sound unless the site sets `renotify`, as on the web.
- `close()` calls `ShellifyBridge.closeNotification()` and fires the `close` event.
- `ShellifyBridge.onNotification()` has no tag. It stays for pages that call the bridge themselves, such as `docs/tools.html`.

Not supported: `click` events (a tap opens the app), and `showNotification()` of a service worker.
