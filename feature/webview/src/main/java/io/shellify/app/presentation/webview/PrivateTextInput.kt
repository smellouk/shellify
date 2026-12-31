package io.shellify.app.presentation.webview

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/** Asks the keyboard not to learn from what is typed into the text fields of [content]. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PrivateTextInput(content: @Composable () -> Unit) = InterceptPlatformTextInput(noLearning, content)

// One for all: another instance would start the keyboard again. Compose has no keyboard option for this flag.
@OptIn(ExperimentalComposeUiApi::class)
private val noLearning = PlatformTextInputInterceptor { request, nextHandler ->
    nextHandler.startInputMethod(NoLearningRequest(request))
}

internal class NoLearningRequest(private val request: PlatformTextInputMethodRequest) : PlatformTextInputMethodRequest {
    override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
        request.createInputConnection(outAttributes).also {
            // Afterwards, because the field sets all options at once.
            outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
}
