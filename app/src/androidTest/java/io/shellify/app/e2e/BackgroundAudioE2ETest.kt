package io.shellify.app.e2e

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.webkit.WebViewFeature
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.BackgroundAudioController
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewServiceProvider
import io.shellify.app.util.LocalTestServer
import io.shellify.core.ui.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** A real page in System WebView plays a sound, and the page itself reports how far it got. */
@RunWith(AndroidJUnit4::class)
class BackgroundAudioE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val controller: BackgroundAudioController get() = (context.applicationContext as WebViewServiceProvider).backgroundAudio
    private val progress = AtomicInteger()
    private val server = LocalTestServer { request ->
        when (request.path) {
            SOUND -> LocalTestServer.Response(quietSound(), contentType = "audio/wav")
            PROGRESS -> LocalTestServer.Response().also { progress.incrementAndGet() }
            else -> LocalTestServer.Response(PAGE.toByteArray())
        }
    }

    // Android 13 and later show the notification of a private app only with this permission.
    @get:Rule
    val permission: GrantPermissionRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        else GrantPermissionRule.grant()

    @After
    fun tearDown() {
        WebViewActivity.webAppOverride = null
        server.close()
    }

    @Test
    fun soundGoesOnBehindAnotherApp_andEndsWithTheWebApp() {
        assumeAudioIsReported()
        open(isEnabled = true).use {
            waitUntil("The notification must name the track") { titleOf(notification()) == TRACK }
            assertEquals(Notification.VISIBILITY_PUBLIC, notification()?.visibility)

            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            SystemClock.sleep(SETTLE_MS)
            val before = progress.get()
            waitUntil("The page must go on playing") { progress.get() >= before + 3 }
            assertTrue(controller.session.value?.isPlaying == true)
        }
        waitUntil("The notification must go away") { notification() == null }
        assertNull(controller.session.value)
    }

    @Test
    fun incognitoApp_showsNeitherNameNorTrack() {
        assumeAudioIsReported()
        open(isEnabled = true, isIncognito = true).use {
            waitUntil("The notification must be shown") { notification() != null }
            val shown = checkNotNull(notification())
            assertEquals(context.getString(R.string.webview_audio_playing), titleOf(shown))
            assertEquals(Notification.VISIBILITY_SECRET, shown.visibility)
            val everything = shown.extras.keySet().joinToString { key -> shown.extras.getCharSequence(key)?.toString().orEmpty() }
            assertFalse(everything, TRACK in everything || APP_NAME in everything)
        }
    }

    @Test
    fun withoutTheOption_nothingIsShown() {
        open(isEnabled = false).use {
            waitUntil("The page must play") { progress.get() >= 3 }
            assertNull(controller.session.value)
            assertNull(notification())
        }
    }

    // Older WebViews, such as the one that Android 11 came with, cannot tell what a page plays.
    private fun assumeAudioIsReported() = assumeTrue(
        "WebView without support for background audio",
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER),
    )

    private fun open(isEnabled: Boolean, isIncognito: Boolean = false): ActivityScenario<WebViewActivity> {
        WebViewActivity.webAppOverride = WebApp(
            name = APP_NAME,
            url = server.baseUrl,
            engineType = EngineType.SYSTEM_WEBVIEW,
            isolationId = "background-audio-test",
            alwaysIncognito = isIncognito,
            backgroundAudioEnabled = isEnabled,
        )
        return ActivityScenario.launch(WebViewActivity::class.java)
    }

    private fun notification(): Notification? = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.map { it.notification }.find { it.channelId == CHANNEL_ID }

    private fun titleOf(notification: Notification?) = notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!condition()) {
            assertTrue(message, SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(POLL_MS)
        }
    }

    /** 30 seconds of a very quiet tone as 16-bit mono WAV: longer than any wait here, and not silent. */
    private fun quietSound(): ByteArray {
        val size = SAMPLE_RATE * SECONDS * 2
        val wav = ByteBuffer.allocate(WAV_HEADER + size).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(WAV_HEADER - 8 + size).put("WAVEfmt ".toByteArray()).putInt(16)
        wav.putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(size)
        repeat(size / 2) { wav.putShort(if (it / 20 % 2 == 0) 50 else -50) }
        return wav.array()
    }

    private companion object {
        const val APP_NAME = "Test radio"
        const val TRACK = "Test track"
        const val CHANNEL_ID = "shellify_background_audio"
        const val SOUND = "/sound.wav"
        const val PROGRESS = "/progress"
        const val PAGE = """<title>$TRACK</title><audio id="sound" src="$SOUND" loop></audio><script>
            sound.addEventListener('timeupdate', () => fetch('$PROGRESS'));
            sound.play();
        </script>"""
        const val SAMPLE_RATE = 8_000
        const val SECONDS = 30
        const val WAV_HEADER = 44
        const val SETTLE_MS = 2_000L
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 100L
    }
}
