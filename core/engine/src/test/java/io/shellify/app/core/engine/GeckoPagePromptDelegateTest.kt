package io.shellify.app.core.engine

import android.app.Application
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptInstanceDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GeckoPagePromptDelegateTest {

    private val asked = mutableListOf<PagePrompt<*>>()
    private val gone = mutableListOf<PagePrompt<*>>()
    private val callback = object : BrowserEngineCallback by mockk(relaxed = true) {
        override fun onPagePrompt(prompt: PagePrompt<*>) {
            asked += prompt
        }

        override fun onPagePromptGone(prompt: PagePrompt<*>) {
            gone += prompt
        }
    }
    private val delegate = GeckoPagePromptDelegate(callback) { null }
    private val session = mockk<GeckoSession>()

    @Test
    fun `a list shows its groups, separators and disabled options in order`() {
        val prompt = choices(
            ChoicePrompt.Type.SINGLE,
            choice("0", "Any", isSelected = true),
            choice("", "", isSeparator = true),
            choice("1", "Fruit", children = arrayOf(choice("2", "Apple"), choice("3", "Pear", isDisabled = true))),
            choice("4", "Sold out", isDisabled = true, children = arrayOf(choice("5", "Fig"))),
        )

        delegate.onChoicePrompt(session, prompt)

        val request = asked.single() as PagePrompt.Choice
        assertFalse(request.isMultiple)
        assertEquals(
            listOf(
                PagePrompt.Choice.Option("0", "Any", isSelected = true),
                PagePrompt.Choice.Separator,
                PagePrompt.Choice.Group("Fruit"),
                PagePrompt.Choice.Option("2", "Apple", isInGroup = true),
                PagePrompt.Choice.Option("3", "Pear", isEnabled = false, isInGroup = true),
                PagePrompt.Choice.Group("Sold out"),
                PagePrompt.Choice.Option("5", "Fig", isEnabled = false, isInGroup = true),
            ),
            request.entries,
        )
    }

    @Test
    fun `one choice is confirmed as one, several as a list`() {
        val single = choices(ChoicePrompt.Type.SINGLE, choice("0", "A"))
        val multiple = choices(ChoicePrompt.Type.MULTIPLE, choice("0", "A"), choice("1", "B"))
        delegate.onChoicePrompt(session, single)
        delegate.onChoicePrompt(session, multiple)

        (asked[0] as PagePrompt.Choice).answer(listOf("0"))
        (asked[1] as PagePrompt.Choice).answer(emptyList())

        verify(exactly = 1) { single.confirm("0") }
        verify(exactly = 1) { multiple.confirm(emptyArray<String>()) }
    }

    @Test
    fun `new options replace the open list, and the answer goes to the new one`() {
        val old = choices(ChoicePrompt.Type.SINGLE, choice("0", "Loading"))
        val new = choices(ChoicePrompt.Type.SINGLE, choice("0", "A"), choice("1", "B"))
        val instance = instanceOf(old)
        delegate.onChoicePrompt(session, old)

        instance().onPromptUpdate(new)
        assertEquals(listOf(asked[0]), gone)
        (asked[0] as PagePrompt.Choice).answer(listOf("0"))
        (asked[1] as PagePrompt.Choice).answer(listOf("1"))

        verify(exactly = 0) { old.confirm(any<String>()) }
        verify(exactly = 1) { new.confirm("1") }
    }

    @Test
    fun `a prompt that Gecko takes back is hidden and a late answer is dropped`() {
        val prompt = prompt<TextPrompt>()
        val instance = instanceOf(prompt)
        delegate.onTextPrompt(session, prompt)

        instance().onPromptDismiss(prompt)
        (asked.single() as PagePrompt.Input).answer("late")

        assertEquals(asked, gone)
        verify(exactly = 1) { prompt.dismiss() }
        verify(exactly = 0) { prompt.confirm(any<String>()) }
    }

    @Test
    fun `only the first answer counts`() {
        val prompt = prompt<TextPrompt>()
        delegate.onTextPrompt(session, prompt)
        val request = asked.single() as PagePrompt.Input

        request.answer("me")
        request.dismiss()

        verify(exactly = 1) { prompt.confirm("me") }
        verify(exactly = 0) { prompt.dismiss() }
    }

    @Test
    fun `closing a popup hides its prompts only, and answers none`() {
        val popup = mockk<GeckoSession>()
        val ofPage = prompt<AlertPrompt>()
        val ofPopup = prompt<AlertPrompt>()
        delegate.onAlertPrompt(session, ofPage)
        delegate.onAlertPrompt(popup, ofPopup)

        delegate.abandonPagePrompts(popup)
        assertEquals(listOf(asked[1]), gone)
        delegate.abandonPagePrompts()

        assertEquals(listOf(asked[1], asked[0]), gone)
        verify(exactly = 0) { ofPage.dismiss() }
        verify(exactly = 0) { ofPopup.dismiss() }
    }

    @Test
    fun `closing a question means no`() {
        val question = prompt<ButtonPrompt>()
        val leave = prompt<BeforeUnloadPrompt>()
        delegate.onButtonPrompt(session, question)
        delegate.onBeforeUnloadPrompt(session, leave)

        asked.forEach { it.dismiss() }

        verify(exactly = 1) { question.confirm(ButtonPrompt.Type.NEGATIVE) }
        verify(exactly = 1) { leave.confirm(AllowOrDeny.DENY) }
    }

    @Test
    fun `yes is passed on`() {
        val question = prompt<ButtonPrompt>()
        val leave = prompt<BeforeUnloadPrompt>()
        delegate.onButtonPrompt(session, question)
        delegate.onBeforeUnloadPrompt(session, leave)

        asked.forEach { (it as PagePrompt.Confirm).answer(true) }

        verify(exactly = 1) { question.confirm(ButtonPrompt.Type.POSITIVE) }
        verify(exactly = 1) { leave.confirm(AllowOrDeny.ALLOW) }
    }

    @Test
    fun `dates and colors are passed on`() {
        val date = mockk<DateTimePrompt>(relaxed = true)
        setField(date, DateTimePrompt::class.java, "type", DateTimePrompt.Type.WEEK)
        setField(date, DateTimePrompt::class.java, "defaultValue", "2026-W12")
        val color = prompt<ColorPrompt>()
        delegate.onDateTimePrompt(session, date)
        delegate.onColorPrompt(session, color)

        val request = asked[0] as PagePrompt.DateTime
        assertEquals(PagePrompt.DateTime.Type.WEEK, request.type)
        assertEquals("2026-W12", request.value)
        request.answer("")
        (asked[1] as PagePrompt.Color).answer("#ff0000")

        verify(exactly = 1) { date.confirm("") }
        verify(exactly = 1) { color.confirm("#ff0000") }
    }

    @Test
    fun `a kind of date Gecko adds later is left to Gecko`() {
        val date = prompt<DateTimePrompt>()

        assertNull(delegate.onDateTimePrompt(session, date))
        assertTrue(asked.isEmpty())
    }

    private inline fun <reified T : BasePrompt> prompt(): T = mockk<T>(relaxed = true) { every { isComplete } returns false }

    /** The delegate that is set on [prompt], once it is. */
    private fun instanceOf(prompt: BasePrompt): () -> PromptInstanceDelegate {
        val instance = slot<PromptInstanceDelegate>()
        every { prompt.setDelegate(capture(instance)) } returns Unit
        return { instance.captured }
    }

    private fun choices(type: Int, vararg choices: ChoicePrompt.Choice): ChoicePrompt = prompt<ChoicePrompt>().also {
        setField(it, ChoicePrompt::class.java, "type", type)
        setField(it, ChoicePrompt::class.java, "choices", choices)
    }

    @Suppress("LongParameterList")
    private fun choice(
        id: String,
        label: String,
        isSelected: Boolean = false,
        isDisabled: Boolean = false,
        isSeparator: Boolean = false,
        children: Array<ChoicePrompt.Choice>? = null,
    ): ChoicePrompt.Choice = mockk<ChoicePrompt.Choice>().also {
        val type = ChoicePrompt.Choice::class.java
        setField(it, type, "id", id)
        setField(it, type, "label", label)
        setField(it, type, "selected", isSelected)
        setField(it, type, "disabled", isDisabled)
        setField(it, type, "separator", isSeparator)
        setField(it, type, "items", children)
    }

    // The classes of GeckoView have no public constructors, only public final fields.
    private fun setField(target: Any, type: Class<*>, name: String, value: Any?) {
        type.getField(name).apply { isAccessible = true }.set(target, value)
    }
}
