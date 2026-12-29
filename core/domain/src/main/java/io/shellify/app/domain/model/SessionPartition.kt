package io.shellify.app.domain.model

/** Where an app keeps its session: the storage partition, or an ephemeral one when [isIncognito]. */
data class SessionPartition(
    val isolationId: String,
    val isIncognito: Boolean,
)
