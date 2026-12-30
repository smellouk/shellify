package io.shellify.app.e2e

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.shellify.app.ShellifyApplication
import io.shellify.app.core.backup.BackupCrypto
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.WebApp
import io.shellify.app.presentation.webview.WebViewActivity
import io.shellify.app.presentation.webview.WebViewViewModel
import io.shellify.app.util.FakeData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * End-to-end coverage for "shared space" categories (issue #15) on the real System WebView,
 * the real WebView profile store and the real database.
 *
 * Profiles only exist on API 33+, so the whole class is limited to those devices.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class SharedSpaceE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: ShellifyApplication
        get() = instrumentation.targetContext.applicationContext as ShellifyApplication

    @Before
    fun setUp() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
        wipeDatabase()
    }

    @After
    fun tearDown() = wipeDatabase()

    // ── Which partition an app opens in ───────────────────────────────────────

    @Test
    fun appsOfSharedCategory_openInOneProfile_outsideAppDoesNot() {
        val category = saveCategory(sharedSpace = true)
        val first = saveApp("First", category.id)
        val second = saveApp("Second", category.id)
        val outside = saveApp("Outside", null)

        assertEquals(profileOf(category.sharedIsolationId), openedProfile(first))
        assertEquals(profileOf(category.sharedIsolationId), openedProfile(second))
        assertEquals(profileOf(outside.isolationId), openedProfile(outside))
    }

    // Only the data can be checked: WebView refuses to delete a profile that this process has loaded.
    @Test
    fun incognitoAppInSharedCategory_neverOpensTheSharedProfile_andLosesItsSessionOnClose() {
        val category = saveCategory(sharedSpace = true)
        val incognito = saveApp("Incognito", category.id, alwaysIncognito = true)
        var isolationId = ""

        launch(incognito).use { scenario ->
            isolationId = scenario.openProfileName().removePrefix(profileOf(""))
            assertFalse(isolationId == category.sharedIsolationId)
            assertFalse(isolationId == incognito.isolationId)
            setCookie(isolationId)
        }

        waitUntil("incognito cookies must be gone") { cookie(isolationId) == null }
    }

    @Test
    fun changingAnOptionWhileShared_keepsThePrivateIsolationId() {
        val category = saveCategory(sharedSpace = true)
        val saved = saveApp("First", category.id)

        launch(saved).use { scenario ->
            scenario.withViewModel { it.onAdBlockChanged(!saved.adBlockEnabled) }
            waitUntil("option must be saved") { reload(saved).adBlockEnabled != saved.adBlockEnabled }
        }

        assertEquals(saved.isolationId, reload(saved).isolationId)
        runBlocking { app.saveCategory(category.copy(sharedSpace = false)) }
        assertEquals(profileOf(saved.isolationId), openedProfile(saved))
    }

    // ── Removing data ─────────────────────────────────────────────────────────

    @Test
    fun panicWipe_removesTheSharedSession() {
        val category = saveCategory(sharedSpace = true)
        val saved = saveApp("First", category.id)
        setCookie(category.sharedIsolationId)

        launch(saved).use { scenario ->
            scenario.withViewModel { it.executePanicWipe() }
            waitUntil("apps must be deleted") { runBlocking { app.getWebApps().first().isEmpty() } }
        }

        waitUntil("shared cookies must be gone") { cookie(category.sharedIsolationId) == null }
    }

    @Test
    fun wipeAndUnlock_removesTheSharedSession() {
        val category = saveCategory(sharedSpace = true)
        val saved = saveApp("First", category.id)
        setCookie(category.sharedIsolationId)

        launch(saved).use { scenario -> scenario.withViewModel { it.onWipeAndUnlock() } }

        waitUntil("shared cookies must be gone") { cookie(category.sharedIsolationId) == null }
        assertEquals(saved.isolationId, reload(saved).isolationId)
    }

    // ── Restore ───────────────────────────────────────────────────────────────

    @Test
    fun restoringBackupFromBeforeSharedSpace_keepsCategoriesAndTheirApps() {
        val restored = restore(
            "INSERT OR REPLACE INTO `categories` (`id`,`name`,`sortIndex`,`icon`,`color`) " +
                "VALUES ('41','Old','0','folder','#6D28D9');",
        )

        assertTrue("restore failed: ${restored.exceptionOrNull()}", restored.isSuccess)
        val categories = runBlocking { app.getCategories().first() }
        assertEquals(listOf("Old"), categories.map { it.name })
        assertFalse(categories.single().sharedSpace)
    }

    @Test
    fun restoredCategory_doesNotInheritTheSessionOfALocalCategoryWithTheSameId() {
        val local = saveCategory(sharedSpace = true)
        setCookie(local.sharedIsolationId)

        restore(
            "INSERT OR REPLACE INTO `categories` (`id`,`name`,`sortIndex`,`icon`,`color`,`sharedSpace`) " +
                "VALUES ('${local.id}','Imported','0','folder','#6D28D9','1');",
        )

        assertEquals("Imported", runBlocking { app.getCategories().first() }.single().name)
        waitUntil("old shared cookies must be gone") { cookie(local.sharedIsolationId) == null }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun wipeDatabase() = runBlocking {
        app.deleteAllApps()
        app.deleteAllCategories()
    }

    private fun saveCategory(sharedSpace: Boolean): Category = runBlocking {
        val category = Category(name = "Shared", sharedSpace = sharedSpace)
        category.copy(id = app.saveCategory(category))
    }

    private fun saveApp(name: String, categoryId: Long?, alwaysIncognito: Boolean = false): WebApp = runBlocking {
        val webApp = FakeData.webApp(
            name = name,
            url = "about:blank",
            categoryId = categoryId,
            alwaysIncognito = alwaysIncognito,
        )
        webApp.copy(id = app.saveWebApp(webApp))
    }

    private fun reload(webApp: WebApp): WebApp = runBlocking { checkNotNull(app.getWebAppById(webApp.id)) }

    private fun launch(webApp: WebApp): ActivityScenario<WebViewActivity> {
        val intent = Intent(app, WebViewActivity::class.java).putExtra(WebViewActivity.EXTRA_APP_ID, webApp.id)
        val scenario = ActivityScenario.launch<WebViewActivity>(intent)
        waitUntil("WebView must be attached") {
            var found = false
            scenario.onActivity { found = findWebView(it.window.decorView) != null }
            found
        }
        return scenario
    }

    private fun openedProfile(webApp: WebApp): String = launch(webApp).use { it.openProfileName() }

    private fun ActivityScenario<WebViewActivity>.openProfileName(): String {
        var name = ""
        onActivity { activity ->
            name = WebViewCompat.getProfile(checkNotNull(findWebView(activity.window.decorView))).name
        }
        return name
    }

    // The activity already created its ViewModel, so the default factory is never asked for one.
    private fun ActivityScenario<WebViewActivity>.withViewModel(block: (WebViewViewModel) -> Unit) {
        onActivity { block(ViewModelProvider(it)[WebViewViewModel::class.java]) }
    }

    private fun findWebView(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
        else -> null
    }

    private fun profileOf(isolationId: String) = "pwa_$isolationId"

    private fun setCookie(isolationId: String) {
        onMain {
            ProfileStore.getInstance().getOrCreateProfile(profileOf(isolationId))
                .cookieManager.setCookie(COOKIE_URL, COOKIE)
        }
        waitUntil("cookie must be stored") { cookie(isolationId) == COOKIE }
    }

    private fun cookie(isolationId: String): String? = onMain {
        ProfileStore.getInstance().getProfile(profileOf(isolationId))?.cookieManager?.getCookie(COOKIE_URL)
    }

    private fun restore(sql: String): Result<Boolean> {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use {
            it.putNextEntry(ZipEntry("db/dump.sql"))
            it.write(sql.toByteArray())
            it.closeEntry()
        }
        val file = File(app.cacheDir, "shared-space-test.pwab")
        file.writeBytes(BackupCrypto.encrypt(zip.toByteArray(), BACKUP_PASSWORD))
        return try {
            runBlocking { app.backupManager.restore(BACKUP_PASSWORD, Uri.fromFile(file)) }
        } finally {
            file.delete()
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        assertTrue(message, condition())
    }

    private companion object {
        const val COOKIE_URL = "https://shared.shellify.test"
        const val COOKIE = "session=abc"
        const val BACKUP_PASSWORD = "backup-password"
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
