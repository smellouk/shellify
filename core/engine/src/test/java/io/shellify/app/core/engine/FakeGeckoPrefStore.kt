package io.shellify.app.core.engine

import kotlinx.coroutines.awaitCancellation

/** Behaves like Gecko's preferences, and on request like a Gecko that refuses, ignores or never answers. */
internal class FakeGeckoPrefStore : GeckoPrefStore {
    val values = mutableMapOf<String, Any>()
    val writes = mutableListOf<Pair<String, Any>>()
    var ignored: String? = null
    var rejected: String? = null
    var isRejectedOnce = false
    var beforeSet: suspend () -> Unit = {}
    var unanswered: String? = null

    override suspend fun set(name: String, value: Any) {
        if (name == unanswered) awaitCancellation()
        beforeSet()
        if (name == rejected) {
            if (isRejectedOnce) rejected = null
            error("rejected")
        }
        writes += name to value
        if (name != ignored) values[name] = value
    }

    override suspend fun get(name: String): Any? = values[name]
}

internal suspend fun GeckoRouting.enterTor(): Boolean = enter(GeckoRoute.Tor) == RouteEntry.READY
