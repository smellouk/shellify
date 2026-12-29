package io.shellify.app.data.local.recovery

/** @property isComplete false when there may be more rows that could not be found */
internal data class RowIds(val ids: List<Long>, val isComplete: Boolean)

/**
 * Finds the rows of [table] one step at a time, from the start and then from the end.
 * What lies between two unreadable places is looked up id by id.
 */
internal fun RawReader.findRowIds(table: String): RowIds {
    val before = mutableListOf<Long>()
    if (walk(before) { "SELECT id FROM `$table` WHERE id > ${it ?: Long.MIN_VALUE} ORDER BY id LIMIT 1" }) {
        return RowIds(before, isComplete = true)
    }
    val after = mutableListOf<Long>()
    walk(after) { "SELECT id FROM `$table` WHERE id < ${it ?: Long.MAX_VALUE} ORDER BY id DESC LIMIT 1" }

    val first = (before.lastOrNull() ?: 0L) + 1
    val last = after.lastOrNull()?.minus(1)
        ?: read("SELECT seq FROM sqlite_sequence WHERE name = ?", table) { if (it.moveToNext()) it.getLong(0) else 0L }
            .getOrDefault(0L)
    val between = (first..last).asSequence().take(MAX_LOOKUPS).takeWhile { canContinue }.filter { id ->
        read("SELECT id FROM `$table` WHERE id = ?", id) { it.moveToNext() }.getOrDefault(false)
    }.toList()
    return RowIds((before + between + after).distinct().sorted(), isComplete = false)
}

/** Follows [next] and collects into [ids]. Returns true when it reached the end without an error. */
private fun RawReader.walk(ids: MutableList<Long>, next: (Long?) -> String): Boolean {
    while (true) {
        val id = read(next(ids.lastOrNull())) { if (it.moveToNext()) it.getLong(0) else null }
            .getOrElse { return false } ?: return true
        // A damaged page can send the search back to where it was.
        if (id in ids.takeLast(1) || ids.size >= MAX_LOOKUPS) return false
        ids += id
    }
}

private const val MAX_LOOKUPS = 10_000
