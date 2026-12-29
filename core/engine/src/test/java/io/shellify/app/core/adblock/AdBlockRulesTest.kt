package io.shellify.app.core.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockRulesTest {

    private val cache = AdBlockFilterCache()

    @Test
    fun `an ad domain is blocked with its subdomains`() {
        assertTrue(cache.shouldBlock("https://securepubads.g.doubleclick.net/tag/js/gpt.js"))
        assertTrue(cache.shouldBlock("https://bidder.criteo.com/cdb"))
    }

    @Test
    fun `a domain that only ends the same is not blocked`() {
        assertFalse(cache.shouldBlock("https://notdoubleclick.net/x"))
        assertFalse(cache.shouldBlock("https://doubleclick.net.example.com/x"))
    }

    @Test
    fun `the sites of ad companies stay usable`() {
        listOf("https://app.hotjar.com/", "https://my.outbrain.com/", "https://mail.yandex.ru/", "https://app.segment.com/")
            .forEach { assertFalse(it, cache.shouldBlock(it)) }
        assertTrue(cache.shouldBlock("https://static.hotjar.com/c/hotjar-1.js"))
    }

    @Test
    fun `tracker domains marked as such cover subdomains, others do not`() {
        cache.loadTrackerRules(sequenceOf("*.tracker.test", "company.test"))
        assertTrue(cache.shouldBlockTracker("https://a.b.tracker.test/p"))
        assertTrue(cache.shouldBlockTracker("https://company.test/p"))
        assertFalse(cache.shouldBlockTracker("https://app.company.test/p"))
    }

    @Test
    fun `the host is read without port, credentials, query and www`() {
        assertEquals("example.com", hostOf("https://www.Example.com:8443/a"))
        assertEquals("example.com", hostOf("https://user:secret@example.com?x=/y"))
        assertNull(hostOf("data-without-scheme"))
    }

    @Test
    fun `rules of the user follow the usual syntax`() {
        val rules = AdBlockRules(listOf("||wide.test^\$script", "exact.test", "/promo/", "  ", "||"))
        assertTrue(rules.matches("https://cdn.wide.test/a.js"))
        assertTrue(rules.matches("https://exact.test:8080/a.js"))
        assertFalse(rules.matches("https://cdn.exact.test/a.js"))
        assertTrue(rules.matches("https://site.test/promo/1.png"))
        assertFalse(rules.matches("https://site.test/a.js"))
    }
}
