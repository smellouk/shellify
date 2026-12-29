package io.shellify.app.domain.recovery

/** What a check of the app database found. The first problem wins: the later checks need the earlier ones to pass. */
sealed interface DatabaseHealth {

    /** No database file yet: a fresh installation. */
    data object Missing : DatabaseHealth

    data object Healthy : DatabaseHealth

    /** The file exists, but the key that opens it is gone. Nothing in it can be read any more. */
    data object KeyLost : DatabaseHealth

    data class Damaged(val detail: String) : DatabaseHealth

    /** The database was written by a newer release of the app. */
    data class NewerVersion(val found: Int, val supported: Int) : DatabaseHealth

    data class UpdateFailed(val detail: String) : DatabaseHealth

    data class UnreadableRows(val rows: List<UnreadableRow>) : DatabaseHealth
}

/**
 * @property name what the user calls the app or category, null when not even that can be read
 * @property isRepairable false when the row has to be dropped
 */
data class UnreadableRow(
    val isWebApp: Boolean,
    val id: Long,
    val name: String?,
    val isRepairable: Boolean,
)
