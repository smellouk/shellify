package io.shellify.app.core.webbridge

/**
 * Builds JS payloads for System WebView notification handling.
 *
 * [buildScript]: full bridge for GRANTED state. Patches window.Notification so that
 * `new Notification()` is forwarded to ShellifyBridge.showNotification() and its `close()` to
 * closeNotification(). System WebView has no Notification of its own that this would hide.
 *
 * [buildPermissionRequestScript]: lightweight interceptor for NOT_ASKED state. Patches
 * window.Notification.requestPermission() to route the request through the native dialog
 * via ShellifyBridge.requestNotificationPermission(). The native side resolves the Promise
 * by calling window.__shellifyResolvePermission(granted) after the dialog closes.
 *
 * Both scripts are idempotent via their own load guards.
 */
object NotificationBridge {

    fun buildScript(): String = SCRIPT

    fun buildPermissionRequestScript(): String = PERMISSION_REQUEST_SCRIPT

    private val SCRIPT = """
(function() {
  if (window.__shellifyNotificationLoaded) return;
  window.__shellifyNotificationLoaded = true;
  var count = 0;
  function ShellifyNotification(title, options) {
    options = options || {};
    var self;
    try { self = Reflect.construct(EventTarget, [], ShellifyNotification); } catch (e) { self = this; }
    self.title = String(title);
    self.body = options.body || '';
    self.icon = options.icon || '';
    self.tag = options.tag ? String(options.tag) : '';
    self.data = options.data === undefined ? null : options.data;
    self.onclose = null;
    // Without a tag of its own a notification must not replace another one, but close() has to find it.
    var key = self.tag
      ? 'tag:' + location.origin + '#' + self.tag
      : 'id:' + Date.now() + '-' + (++count) + '-' + Math.random();
    var isClosed = false;
    self.close = function() {
      if (isClosed) return;
      isClosed = true;
      if (window.ShellifyBridge) window.ShellifyBridge.closeNotification(key);
      setTimeout(function() {
        var event = new Event('close');
        if (self.dispatchEvent) self.dispatchEvent(event);
        if (typeof self.onclose === 'function') self.onclose(event);
      }, 0);
    };
    if (window.ShellifyBridge) {
      window.ShellifyBridge.showNotification(
        self.title, String(self.body), String(self.icon), key, !!self.tag && !options.renotify
      );
    }
    return self;
  }
  if (window.EventTarget) ShellifyNotification.prototype = Object.create(EventTarget.prototype);
  window.Notification = ShellifyNotification;
  window.Notification.permission = 'granted';
  window.Notification.requestPermission = function(cb) {
    if (cb) cb('granted');
    return Promise.resolve('granted');
  };
})();
""".trimIndent()

    private val PERMISSION_REQUEST_SCRIPT = """
(function() {
  if (window.__shellifyPermRequestLoaded) return;
  window.__shellifyPermRequestLoaded = true;
  var _resolve = null;
  window.__shellifyResolvePermission = function(granted) {
    window.Notification.permission = granted ? 'granted' : 'denied';
    if (_resolve) { _resolve(granted ? 'granted' : 'denied'); _resolve = null; }
  };
  var Orig = window.Notification;
  window.Notification = function(title, options) {
    if (Orig) { try { return new Orig(title, options); } catch(e) {} }
  };
  window.Notification.permission = 'default';
  window.Notification.requestPermission = function(cb) {
    return new Promise(function(resolve) {
      _resolve = function(r) { if (cb) cb(r); resolve(r); };
      if (window.ShellifyBridge) {
        window.ShellifyBridge.requestNotificationPermission();
      } else {
        window.__shellifyResolvePermission(false);
      }
    });
  };
})();
""".trimIndent()
}
