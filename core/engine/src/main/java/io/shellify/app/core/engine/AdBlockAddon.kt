package io.shellify.app.core.engine

/**
 * The ad blockers that a user can add to GeckoView instead of its built-in lists alone.
 *
 * Before adding one, check which hosts it contacts and what it sends: Shellify promises no analytics.
 *
 * [permissions] and [sites] are what the reviewed release asks for. A release that wants more is refused
 * until someone has looked at it and extended the entry here.
 */
enum class AdBlockAddon(
    internal val id: String,
    private val slug: String,
    /** Download size, for the settings. */
    val sizeMb: Int,
    internal val permissions: Set<String>,
    internal val sites: Set<String>,
) {
    UBLOCK_ORIGIN(
        id = "uBlock0@raymondhill.net",
        slug = "ublock-origin",
        sizeMb = 5,
        permissions = setOf(
            "alarms", "dns", "menus", "privacy", "publicSuffix", "storage", "tabs", "unlimitedStorage",
            "webNavigation", "webRequest", "webRequestBlocking",
        ),
        // All sites, and once more by name the pages with links that add a filter list.
        sites = setOf(
            "<all_urls>", "http://*/*", "https://*/*", "file://*/*",
            "https://easylist.to/*", "https://*.fanboy.co.nz/*", "https://filterlists.com/*",
            "https://forums.lanik.us/*", "https://github.com/*", "https://*.github.io/*",
            "https://github.com/uBlockOrigin/*", "https://ublockorigin.github.io/*",
            "https://*.reddit.com/r/uBlockOrigin/*",
        ),
    ),
    ;

    /** Always the current release, as reviewed and signed by Mozilla. Gecko verifies the signature. */
    internal val downloadUrl: String get() = "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"

    /** What this add-on asks for beyond the reviewed release. Gecko mixes sites into both lists. */
    internal fun unknownIn(requested: Collection<String>): Set<String> = requested.toSet() - permissions - sites

    internal companion object {
        fun ofId(id: String): AdBlockAddon? = entries.firstOrNull { it.id == id }
    }
}
