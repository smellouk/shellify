package io.shellify.app.core.audio

/**
 * JavaScript that tells Shellify what a page in System WebView plays. WebView has no interface for that,
 * and it switches the Media Session API off, which pages use to name a track and to offer the next one.
 */
internal object AudioPageScript {
    /** Name of the object through which a page and [SystemWebViewAudio] talk. */
    const val CHANNEL = "__shellifyMedia"

    /**
     * Runs before the page's own scripts, in every frame. Follows each audio and video element, and gives
     * the page the Media Session API that WebView lacks.
     *
     * Muted media and short sounds, such as the ones of a chat, are not playback the user wants to control.
     */
    val documentStart = """
        (function() {
            var channel = window.$CHANNEL;
            if (!channel || channel.onmessage) return;
            var MIN_SECONDS = 3, MAX_TEXT = 200;
            var watched = new WeakSet(), playing = new Set(), last = null;
            var handlers = {}, metadata = null, playbackState = 'none', sent = null, isPlanned = false;

            function text(value) { return value ? String(value).slice(0, MAX_TEXT) : ''; }
            function send() {
                isPlanned = false;
                var status = playing.size ? 'playing' : last ? 'paused' : 'none';
                if (status === 'none' && sent === null) return;
                var message = JSON.stringify(status === 'none' ? { status: status } : {
                    status: status,
                    title: text((metadata && metadata.title) || document.title),
                    artist: text(metadata && metadata.artist),
                    next: !!handlers.nexttrack,
                    previous: !!handlers.previoustrack
                });
                if (message === sent) return;
                sent = message;
                channel.postMessage(message);
            }
            // One message for all changes the page makes at once. Not a timer: those are slow in the background.
            function plan() {
                if (isPlanned) return;
                isPlanned = true;
                Promise.resolve().then(send);
            }

            function isAudible(media) {
                return !media.paused && !media.ended && !media.muted && media.volume > 0 && !(media.duration < MIN_SECONDS);
            }
            function update(media, isStart) {
                if (isAudible(media)) {
                    if (isStart || playing.has(media)) { playing.add(media); last = media; }
                } else {
                    playing.delete(media);
                    if (last === media && (!media.paused || media.ended)) last = null;
                }
                if (!last && playing.size) last = Array.from(playing).pop();
                plan();
            }
            function watch(media) {
                if (!(media instanceof HTMLMediaElement) || watched.has(media)) return;
                watched.add(media);
                ['pause', 'ended', 'durationchange'].forEach(function(type) {
                    media.addEventListener(type, function() { update(media, false); });
                });
                ['playing', 'volumechange'].forEach(function(type) {
                    media.addEventListener(type, function() { update(media, true); });
                });
                media.addEventListener('emptied', function() {
                    playing.delete(media);
                    if (last === media) last = null;
                    plan();
                });
            }
            window.addEventListener('play', function(event) { watch(event.target); }, true);
            // Elements that were never added to the document do not reach the listener above.
            var proto = HTMLMediaElement.prototype, play = proto.play;
            proto.play = function() { watch(this); return play.apply(this, arguments); };

            function handle(action) {
                if (!handlers[action]) return false;
                try { handlers[action]({ action: action }); } catch (error) { console.error(error); }
                return true;
            }
            function silence() { Array.from(playing).forEach(function(media) { media.pause(); }); }
            channel.onmessage = function(event) {
                var action = event.data;
                if (action === 'play') {
                    var media = last;
                    if (!handle(action) && media) Promise.resolve(play.call(media)).catch(function() {});
                } else if (action === 'pause') {
                    handle(action);
                    silence();
                } else if (action === 'stop') {
                    if (!handle(action)) handle('pause');
                    silence();
                    last = null;
                    plan();
                } else {
                    handle(action);
                }
            };
            window.addEventListener('pagehide', function() {
                if (sent === null) return;
                sent = null;
                channel.postMessage(JSON.stringify({ status: 'none' }));
            });
            window.addEventListener('pageshow', function(event) { if (event.persisted) plan(); });

            if (!window.MediaMetadata) {
                window.MediaMetadata = function MediaMetadata(init) {
                    init = init || {};
                    this.title = String(init.title || '');
                    this.artist = String(init.artist || '');
                    this.album = String(init.album || '');
                    this.artwork = init.artwork || [];
                };
            }
            Object.defineProperty(navigator, 'mediaSession', { configurable: true, value: {
                get metadata() { return metadata; },
                set metadata(value) { metadata = value; plan(); },
                get playbackState() { return playbackState; },
                set playbackState(value) { playbackState = value; },
                setActionHandler: function(action, handler) {
                    if (handler) handlers[action] = handler; else delete handlers[action];
                    plan();
                },
                setPositionState: function() {},
                setCameraActive: function() {},
                setMicrophoneActive: function() {}
            } });
        })();
    """.trimIndent()
}
