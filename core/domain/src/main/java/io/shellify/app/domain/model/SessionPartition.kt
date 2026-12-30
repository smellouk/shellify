package io.shellify.app.domain.model

/**
 * Where an app keeps its session: the storage partition, or an ephemeral one when [isIncognito]. An open session also
 * keeps its way to the internet, so another [customProxy] needs a new session as well.
 */
data class SessionPartition(
    val isolationId: String,
    val isIncognito: Boolean,
    val customProxy: CustomProxy? = null,
)
