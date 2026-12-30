package io.shellify.app.domain.model

/**
 * Where an app keeps its session: the storage partition, or an ephemeral one when [isIncognito]. A session keeps
 * the way to the internet it was opened with, so [useTor] and [customProxy] tell two of them apart as well.
 */
data class SessionPartition(
    val isolationId: String,
    val isIncognito: Boolean,
    val useTor: Boolean,
    val customProxy: CustomProxy? = null,
)
