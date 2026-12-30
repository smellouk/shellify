package io.shellify.app.core.download

import org.json.JSONObject

/**
 * JavaScript that System WebView needs for downloads made by the page itself. WebView reports only
 * a `blob:` URL: not its bytes, and not the name from `<a download="…">`. Many pages also revoke the
 * URL right after the click, so by the time WebView reports it, it can no longer be read.
 */
internal object DownloadPageScript {
    const val READY = "ready:"
    const val DATA = "data:"
    const val END = "end"
    private const val CHUNK_BYTES = 512 * 1024

    /**
     * Runs before the page's own scripts. Remembers blobs until a minute after they are revoked,
     * and the last clicked download link. Gives the page nothing it did not already have.
     */
    val documentStart = """
        (function() {
            if (window.__shellifyDownloads) return;
            var blobs = new Map(), last = null;
            var create = URL.createObjectURL, revoke = URL.revokeObjectURL;
            URL.createObjectURL = function(source) {
                var url = create.apply(URL, arguments);
                if (source instanceof Blob) blobs.set(url, source);
                return url;
            };
            URL.revokeObjectURL = function(url) {
                revoke.apply(URL, arguments);
                setTimeout(function() { blobs.delete(url); }, 60000);
            };
            function remember(link) {
                if (link && link.href && link.download) last = { href: link.href, name: link.download };
            }
            document.addEventListener('click', function(event) {
                var target = event.target;
                remember(target && target.closest ? target.closest('a[download]') : null);
            }, true);
            // Links that were never added to the document do not reach the listener above.
            var proto = HTMLAnchorElement.prototype, click = proto.click, dispatch = proto.dispatchEvent;
            proto.click = function() { remember(this); return click.apply(this, arguments); };
            proto.dispatchEvent = function(event) {
                if (event && event.type === 'click') remember(this);
                return dispatch.apply(this, arguments);
            };
            Object.defineProperty(window, '__shellifyDownloads', { value: {
                blob: function(url) { return blobs.get(url); },
                name: function(url) { return last && last.href === url ? last.name : null; }
            } });
        })();
    """.trimIndent()

    fun suggestedName(url: String): String =
        "window.__shellifyDownloads ? window.__shellifyDownloads.name(${JSONObject.quote(url)}) : null"

    /** Waits for a message port sent with [token], then sends the blob at [url] through it chunk by chunk. */
    fun blobReader(token: String, url: String): String = """
        (function(token, url) {
            window.addEventListener('message', function onPort(event) {
                if (event.data !== token || !event.ports[0]) return;
                window.removeEventListener('message', onPort, true);
                event.stopImmediatePropagation();
                var port = event.ports[0];
                var fail = function() { port.postMessage('fail'); };
                var kept = window.__shellifyDownloads && window.__shellifyDownloads.blob(url);
                (kept ? Promise.resolve(kept) : fetch(url).then(function(r) { return r.blob(); })).then(function(blob) {
                    var position = 0;
                    port.onmessage = function() {
                        if (position >= blob.size) { port.postMessage('$END'); return; }
                        var reader = new FileReader();
                        reader.onload = function() {
                            port.postMessage('$DATA' + reader.result.slice(reader.result.indexOf(',') + 1));
                        };
                        reader.onerror = fail;
                        reader.readAsDataURL(blob.slice(position, position + $CHUNK_BYTES));
                        position += $CHUNK_BYTES;
                    };
                    port.postMessage('$READY' + blob.size);
                }).catch(fail);
            }, true);
        })(${JSONObject.quote(token)}, ${JSONObject.quote(url)});
    """.trimIndent()
}
