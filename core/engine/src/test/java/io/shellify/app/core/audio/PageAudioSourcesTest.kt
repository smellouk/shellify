package io.shellify.app.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PageAudioSourcesTest {

    private val reported = mutableListOf<PageAudio>()
    private val sources = PageAudioSources<String> { reported += it }

    private fun playing(title: String) = PageAudio(AudioStatus.PLAYING, title)
    private fun paused(title: String) = PageAudio(AudioStatus.PAUSED, title)

    @Test
    fun `shows the sound that started last, and the other one when it stops`() {
        sources.update("page", playing("Song"))
        sources.update("ad", playing("Ad"))
        sources.update("ad", PageAudio.NONE)
        assertEquals(listOf(playing("Song"), playing("Ad"), playing("Song")), reported)
    }

    @Test
    fun `prefers what plays over what is paused`() {
        sources.update("page", playing("Song"))
        sources.update("frame", playing("Video"))
        sources.update("frame", paused("Video"))
        assertEquals(playing("Song"), reported.last())

        sources.update("page", paused("Song"))
        sources.update("frame", playing("Video"))
        assertEquals(playing("Video"), reported.last())
    }

    @Test
    fun `reports nothing twice`() {
        sources.update("page", PageAudio.NONE)
        sources.update("page", playing("Song"))
        sources.update("page", playing("Song"))
        assertEquals(listOf(playing("Song")), reported)
    }

    @Test
    fun `pausing reaches everything, and playing only what is shown`() {
        sources.update("page", playing("Song"))
        sources.update("frame", playing("Video"))
        assertEquals(listOf("page", "frame"), sources.targetsOf(AudioCommand.PAUSE))
        assertEquals(listOf("page", "frame"), sources.targetsOf(AudioCommand.STOP))
        assertEquals(listOf("frame"), sources.targetsOf(AudioCommand.PLAY))
        assertEquals(listOf("frame"), sources.targetsOf(AudioCommand.NEXT))
    }

    @Test
    fun `ends with the page`() {
        sources.update("page", playing("Song"))
        sources.removeIf { it == "page" }
        assertEquals(PageAudio.NONE, reported.last())
        assertEquals(emptyList<String>(), sources.targetsOf(AudioCommand.PLAY))
    }

    @Test
    fun `a page with endless frames is not followed endlessly`() {
        repeat(100) { sources.update("frame $it", playing("$it")) }
        assertEquals(32, sources.targetsOf(AudioCommand.PAUSE).size)
    }
}
