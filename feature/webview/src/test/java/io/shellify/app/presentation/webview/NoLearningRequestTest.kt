package io.shellify.app.presentation.webview

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NoLearningRequestTest {

    @Test
    fun `adds the flag to the options that the field sets`() {
        val connection = mockk<InputConnection>()
        val field = PlatformTextInputMethodRequest { info ->
            info.imeOptions = EditorInfo.IME_ACTION_SEARCH
            connection
        }
        val info = EditorInfo()

        assertSame(connection, NoLearningRequest(field).createInputConnection(info))
        assertEquals(EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, info.imeOptions)
    }
}
