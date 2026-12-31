package io.shellify.app.core.display

import android.net.Uri

/**
 * Darkens pages in GeckoView that stay light although they are asked to be dark. System WebView does this
 * itself, Gecko has nothing for it.
 *
 * The colors of the whole page are inverted, and those of photos and videos inverted back. What a page looks
 * like is measured, because hardly any page says whether it has a dark theme.
 */
internal object DarkPageScript {
    // Plain, not through eval(): many sites forbid that with their content security policy.
    fun uri(isDark: Boolean): String = "javascript:" + Uri.encode("void(${script.trimIndent()})($isDark)")

    private const val MEDIA =
        """:is(img:not([src*=".svg"], [src^="data:image/svg"]), video, iframe, embed, object, [style*="url("])"""

    /**
     * In Gecko the filter of the root covers all that the page draws, open dialogs included. An SVG image is
     * mostly an icon in the color of the text, so it is inverted with it.
     */
    private const val STYLE = """
        html { filter: invert(1) hue-rotate(180deg) !important; }
        $MEDIA { filter: invert(1) hue-rotate(180deg) !important; }
        $MEDIA $MEDIA { filter: none !important; }
    """

    private val script = """
        function(isDark) {
            var KEY = '__shellifyDark', known = window[KEY];
            if (known) return known(isDark);
            if (!isDark || !document.documentElement) return;
            var STEPS = [0.1, 0.5, 0.9], RECHECKS = [300, 1000, 3000], LIGHT = 128;
            var sheet = new CSSStyleSheet(), isWanted = true, timer = 0;
            sheet.replaceSync(`$STYLE`);

            function brightness(color) {
                var parts = /^rgba?\(/.test(color) ? color.match(/[\d.]+/g).map(Number) : pixel(color);
                if (parts.length > 3 && parts[3] < 0.5) return null;
                return 0.299 * parts[0] + 0.587 * parts[1] + 0.114 * parts[2];
            }
            function pixel(color) {
                var canvas = document.createElement('canvas');
                canvas.width = canvas.height = 1;
                var context = canvas.getContext('2d');
                context.fillStyle = color;
                context.fillRect(0, 0, 1, 1);
                var data = context.getImageData(0, 0, 1, 1).data;
                return [data[0], data[1], data[2], data[3] / 255];
            }
            // Null where a picture hides what the page itself looks like.
            function brightnessAt(x, y) {
                var element = document.elementFromPoint(x, y);
                while (element) {
                    if (/^(img|video|canvas|iframe|embed|object)$/i.test(element.tagName)) return null;
                    var style = getComputedStyle(element), value = brightness(style.backgroundColor);
                    if (style.backgroundImage !== 'none') return null;
                    if (value !== null) return value;
                    element = element.parentElement || (element.getRootNode() || {}).host;
                }
                // The color of the body fills the window, also below its end.
                var page = document.body && brightness(getComputedStyle(document.body).backgroundColor);
                if (typeof page === 'number') return page;
                return /dark/.test(getComputedStyle(document.documentElement).colorScheme) ? 0 : 255;
            }
            function isLight() {
                var light = 0, dark = 0;
                STEPS.forEach(function(x) {
                    STEPS.forEach(function(y) {
                        var value = brightnessAt(innerWidth * x, innerHeight * y);
                        if (value !== null) value < LIGHT ? dark++ : light++;
                    });
                });
                return light === dark ? isOn() : light > dark;
            }
            function isOn() { return document.adoptedStyleSheets.indexOf(sheet) >= 0; }
            function update() {
                // Full screen is mostly a video in a black frame, which would turn white.
                var shouldBeOn = isWanted && !document.fullscreenElement && isLight();
                if (shouldBeOn === isOn()) return;
                document.adoptedStyleSheets = shouldBeOn
                    ? Array.from(document.adoptedStyleSheets).concat(sheet)
                    : Array.from(document.adoptedStyleSheets).filter(function(other) { return other !== sheet; });
            }
            function updateSoon() {
                clearTimeout(timer);
                timer = setTimeout(update, RECHECKS[0]);
            }
            function start(isDarkNow) {
                isWanted = isDarkNow;
                update();
                if (isWanted) RECHECKS.forEach(function(delay) { setTimeout(update, delay); });
            }
            // Pages switch their own theme with an attribute of one of these two.
            var observer = new MutationObserver(updateSoon);
            observer.observe(document.documentElement, { attributes: true });
            if (document.body) observer.observe(document.body, { attributes: true });
            document.addEventListener('fullscreenchange', update);
            Object.defineProperty(window, KEY, { value: start });
            start(true);
        }
    """
}
