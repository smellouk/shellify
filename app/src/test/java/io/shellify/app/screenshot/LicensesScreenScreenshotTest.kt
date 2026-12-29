package io.shellify.app.screenshot

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.util.withJson
import io.shellify.app.presentation.settings.LicensesScreen
import io.shellify.app.presentation.theme.ShellifyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LicensesScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun initialState() {
        composeTestRule.setContent {
            ShellifyTheme {
                LicensesScreen(onBack = {}, libraries = libraries)
            }
        }
        composeTestRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    private companion object {
        // Fixed, so that updating a dependency does not change the image.
        val libraries: Libs = Libs.Builder().withJson(
            """
            {
              "libraries": [
                {
                  "uniqueId": "org.example:first",
                  "artifactVersion": "1.2.3",
                  "name": "First library",
                  "developers": [{ "name": "First author" }],
                  "licenses": ["Apache-2.0"]
                },
                {
                  "uniqueId": "org.example:second",
                  "artifactVersion": "4.5.6",
                  "name": "Second library",
                  "developers": [{ "name": "Second author" }],
                  "licenses": ["MIT"]
                }
              ],
              "licenses": {
                "Apache-2.0": { "name": "Apache License 2.0", "hash": "Apache-2.0" },
                "MIT": { "name": "MIT License", "hash": "MIT" }
              }
            }
            """.trimIndent().toByteArray(),
        ).build()
    }
}
