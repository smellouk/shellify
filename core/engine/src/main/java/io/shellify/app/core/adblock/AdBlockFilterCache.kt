package io.shellify.app.core.adblock

/**
 * Compiled ad-block rules split into host rules and substring patterns.
 * Also carries a parallel tracker host set loaded from the bundled EasyPrivacy asset.
 * Inspired by AppForge's AdBlockFilterCache.
 *
 * Collections are CopyOnWrite variants so concurrent reads from WebViewClient.shouldInterceptRequest
 * (background thread) and writes from loadBuiltInRules / loadTrackerRules / addCustomRules
 * (main thread or IO thread) do not race (WR-04).
 */
class AdBlockFilterCache {

    private val adRules = AdBlockRules()

    // Parallel tracker rule set, loaded from assets/easyprivacy_domains.txt.
    // Evaluated independently from ad-block rules; gated by trackerBlockingEnabled flag in AdBlocker.
    private val blockedTrackerHosts = HostRules()

    fun shouldBlockTracker(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host in blockedTrackerHosts
    }

    fun loadTrackerRules(lines: Sequence<String>) {
        blockedTrackerHosts.add(lines.map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.toList())
    }

    init {
        loadBuiltInRules()
    }

    fun shouldBlock(url: String): Boolean = adRules.matches(url)

    private fun loadBuiltInRules() {
        adRules.hosts.add(
            listOf(
                "*.doubleclick.net",
                "*.googleadservices.com",
                "*.googlesyndication.com",
                "*.adnxs.com",
                "*.advertising.com",
                "ads.yahoo.com",
                "adservice.google.com",
                "*.amazon-adsystem.com",
                "*.adsymptotic.com",
                "*.moatads.com",
                "*.criteo.com",
                "*.criteo.net",
                "outbrain.com",
                "widgets.outbrain.com",
                "odb.outbrain.com",
                "taboola.com",
                "cdn.taboola.com",
                "trc.taboola.com",
                "*.revcontent.com",
                "*.pubmatic.com",
                "*.openx.net",
                "*.rubiconproject.com",
                "appnexus.com",
                "*.smartadserver.com",
                "*.adform.net",
                "*.quantserve.com",
                "*.scorecardresearch.com",
                "*.omtrdc.net",
                "*.adobedtm.com",
                "*.demdex.net",
                "*.adsafeprotected.com",
                "*.googletagservices.com",
                "*.googletagmanager.com",
                "yandex.ru",
                "mc.yandex.ru",
                "an.yandex.ru",
                "hotjar.com",
                "static.hotjar.com",
                "script.hotjar.com",
                "mixpanel.com",
                "cdn.mxpnl.com",
                "segment.com",
                "cdn.segment.com",
                "*.segment.io",
                "fullstory.com",
                "edge.fullstory.com",
                "rs.fullstory.com",
                "mouseflow.com",
                "cdn.mouseflow.com",
            ),
        )

        // Substring patterns for ad paths
        adRules.patterns += listOf(
            "/ads/",
            "/ad/",
            "/adserver/",
            "/banners/",
            "/pop.js",
            "/popup.js",
            "pagead",
            "adsbygoogle",
            "prebid.js",
            "/vast/",
            "/vpaid/",
        )
    }

    fun addCustomRules(rules: List<String>) = adRules.addFilters(rules)
}
