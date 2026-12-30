package io.shellify.app.domain.model

/**
 * Where an app keeps its session: the storage partition, or an ephemeral one when [isIncognito]. A session
 * that was opened with or without Tor stays that way, so [useTor] tells two of them apart as well.
 */
data class SessionPartition(
    val isolationId: String,
    val isIncognito: Boolean,
    val useTor: Boolean,
)
