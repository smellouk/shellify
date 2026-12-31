package io.shellify.app.core.engine

import io.shellify.app.domain.model.CustomProxy
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptInstanceDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/**
 * Hands what a page asks the user to the host as a [PagePrompt]. GeckoView has no dialogs of its own: without this
 * a `<select>` does not open and `confirm()` answers no.
 */
internal open class GeckoPagePromptDelegate(
    private val callback: BrowserEngineCallback,
    appProxy: () -> CustomProxy?,
) : GeckoCertificatePromptDelegate(callback, appProxy) {

    private class Open(val session: GeckoSession, val request: PagePrompt<*>)

    private val open = mutableMapOf<BasePrompt, Open>()

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { _: Unit? -> prompt.dismiss() }) {
            PagePrompt.Message(prompt.title, prompt.message.orEmpty(), it)
        }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { isYes: Boolean? ->
            prompt.confirm(if (isYes == true) ButtonPrompt.Type.POSITIVE else ButtonPrompt.Type.NEGATIVE)
        }) {
            PagePrompt.Confirm(prompt.title, PagePrompt.Confirm.Question.FROM_PAGE, prompt.message.orEmpty(), it)
        }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { text: String? -> text?.let(prompt::confirm) ?: prompt.dismiss() }) {
            PagePrompt.Input(prompt.title, prompt.message.orEmpty(), prompt.defaultValue.orEmpty(), it)
        }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { isYes: Boolean? -> prompt.confirm(allowIf(isYes)) }) {
            PagePrompt.Confirm(prompt.title, PagePrompt.Confirm.Question.LEAVE_PAGE, onAnswer = it)
        }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { isYes: Boolean? -> prompt.confirm(allowIf(isYes)) }) {
            PagePrompt.Confirm(prompt.title, PagePrompt.Confirm.Question.SEND_FORM_AGAIN, onAnswer = it)
        }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse>? {
        val type = when (prompt.type) {
            DateTimePrompt.Type.DATE -> PagePrompt.DateTime.Type.DATE
            DateTimePrompt.Type.MONTH -> PagePrompt.DateTime.Type.MONTH
            DateTimePrompt.Type.WEEK -> PagePrompt.DateTime.Type.WEEK
            DateTimePrompt.Type.TIME -> PagePrompt.DateTime.Type.TIME
            DateTimePrompt.Type.DATETIME_LOCAL -> PagePrompt.DateTime.Type.DATE_TIME
            else -> return null
        }
        return ask(session, prompt, { text: String? -> text?.let(prompt::confirm) ?: prompt.dismiss() }) {
            PagePrompt.DateTime(
                title = prompt.title,
                type = type,
                value = prompt.defaultValue.orEmpty(),
                min = prompt.minValue.orEmpty(),
                max = prompt.maxValue.orEmpty(),
                onAnswer = it,
            )
        }
    }

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt): GeckoResult<PromptResponse>? =
        ask(session, prompt, { color: String? -> color?.let(prompt::confirm) ?: prompt.dismiss() }) {
            PagePrompt.Color(prompt.title, prompt.defaultValue.orEmpty(), prompt.predefinedValues?.toList().orEmpty(), it)
        }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse>? =
        askChoice(session, prompt, GeckoResult())

    private fun askChoice(session: GeckoSession, prompt: ChoicePrompt, result: GeckoResult<PromptResponse>) =
        ask(session, prompt, { ids: List<String>? -> prompt.choose(ids) }, result) {
            PagePrompt.Choice(
                title = prompt.title,
                entries = prompt.choices.flatMap { choice -> choice.toEntries() },
                isMultiple = prompt.type == ChoicePrompt.Type.MULTIPLE,
                isMenu = prompt.type == ChoicePrompt.Type.MENU,
                onAnswer = it,
            )
        }

    private fun ChoicePrompt.choose(ids: List<String>?): PromptResponse = when {
        ids == null -> dismiss()
        type == ChoicePrompt.Type.MULTIPLE -> confirm(ids.toTypedArray())
        else -> ids.firstOrNull()?.let(::confirm) ?: dismiss()
    }

    private fun <T : Any> ask(
        session: GeckoSession,
        prompt: BasePrompt,
        respond: (T?) -> PromptResponse,
        result: GeckoResult<PromptResponse> = GeckoResult(),
        request: (onAnswer: (T?) -> Unit) -> PagePrompt<T>,
    ): GeckoResult<PromptResponse> {
        val asked = request { value ->
            // Not in the list any more: the page is gone, and nobody waits for the answer.
            if (open.remove(prompt) != null && !prompt.isComplete) result.complete(respond(value))
        }
        open[prompt] = Open(session, asked)
        prompt.setDelegate(object : PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) {
                if (withdraw(prompt) && !prompt.isComplete) result.complete(prompt.dismiss())
            }

            // The page changed the options of an open list. Gecko waits for the answer of the new prompt, in the old result.
            override fun onPromptUpdate(updated: BasePrompt) {
                if (updated is ChoicePrompt && withdraw(prompt)) askChoice(session, updated, result)
            }
        })
        callback.onPagePrompt(asked)
        return result
    }

    private fun withdraw(prompt: BasePrompt): Boolean {
        val gone = open.remove(prompt) ?: return false
        callback.onPagePromptGone(gone.request)
        return true
    }

    /** [session] is closed or crashed, or all of them are when it is null. Gecko does not take their prompts back itself. */
    fun abandonPagePrompts(session: GeckoSession? = null) {
        open.filterValues { session == null || it.session === session }.keys.forEach(::withdraw)
    }

    private fun allowIf(isYes: Boolean?) = if (isYes == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY
}

private fun ChoicePrompt.Choice.toEntries(
    isGroupEnabled: Boolean = true,
    isInGroup: Boolean = false,
): List<PagePrompt.Choice.Entry> {
    val children = items
    return when {
        separator -> listOf(PagePrompt.Choice.Separator)
        children != null ->
            listOf(PagePrompt.Choice.Group(label)) + children.flatMap { it.toEntries(isGroupEnabled && !disabled, isInGroup = true) }
        else -> listOf(PagePrompt.Choice.Option(id, label, selected, isGroupEnabled && !disabled, isInGroup))
    }
}
