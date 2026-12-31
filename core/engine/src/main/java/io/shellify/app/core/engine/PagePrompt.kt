package io.shellify.app.core.engine

/**
 * A page asks the user something and waits: a message, a list to choose from, or a date, time or color.
 * GeckoView only, because the System WebView shows its own dialogs for these.
 *
 * The host must call [answer] or [dismiss]. Only the first call counts, because the engine rejects a second one.
 *
 * @property title what the engine says about who is asking, if anything.
 */
sealed class PagePrompt<T : Any>(val title: String?, private val onAnswer: (T?) -> Unit) {

    private var isAnswered = false

    fun answer(value: T) = finish(value)

    /** The user closed it without an answer. */
    fun dismiss() = finish(null)

    private fun finish(value: T?) {
        if (isAnswered) return
        isAnswered = true
        onAnswer(value)
    }

    class Message(title: String?, val message: String, onAnswer: (Unit?) -> Unit) : PagePrompt<Unit>(title, onAnswer)

    class Confirm(
        title: String?,
        val question: Question,
        val message: String = "",
        onAnswer: (Boolean?) -> Unit,
    ) : PagePrompt<Boolean>(title, onAnswer) {
        enum class Question {
            /** The page wrote the question. */
            FROM_PAGE,

            /** The page says it has unsaved input, and is about to be left. */
            LEAVE_PAGE,

            /** Loading the page again would send its form a second time. */
            SEND_FORM_AGAIN,
        }
    }

    class Input(title: String?, val message: String, val value: String, onAnswer: (String?) -> Unit) :
        PagePrompt<String>(title, onAnswer)

    /**
     * Answered with the ids of what is chosen.
     *
     * @property isMenu the entries are commands, so none of them is the current one.
     */
    class Choice(
        title: String?,
        val entries: List<Entry>,
        val isMultiple: Boolean = false,
        val isMenu: Boolean = false,
        onAnswer: (List<String>?) -> Unit,
    ) : PagePrompt<List<String>>(title, onAnswer) {

        sealed interface Entry

        data class Option(
            val id: String,
            val label: String,
            val isSelected: Boolean = false,
            val isEnabled: Boolean = true,
            val isInGroup: Boolean = false,
        ) : Entry

        data class Group(val label: String) : Entry

        data object Separator : Entry
    }

    /** All values, and the answer, are written as HTML writes them for [type]. Empty means none. */
    class DateTime(
        title: String?,
        val type: Type,
        val value: String,
        val min: String = "",
        val max: String = "",
        onAnswer: (String?) -> Unit,
    ) : PagePrompt<String>(title, onAnswer) {
        enum class Type { DATE, MONTH, WEEK, TIME, DATE_TIME }
    }

    /**
     * Colors, and the answer, are written as `#rrggbb`.
     *
     * @property suggestions what the page offers. The user may still pick another one.
     */
    class Color(title: String?, val value: String, val suggestions: List<String>, onAnswer: (String?) -> Unit) :
        PagePrompt<String>(title, onAnswer)
}
