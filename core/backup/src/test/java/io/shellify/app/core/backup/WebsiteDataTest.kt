package io.shellify.app.core.backup

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WebsiteDataTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var old: File
    private lateinit var new: File

    @Before
    fun setUp() {
        old = folder.newFolder("old")
        new = folder.newFolder("new")
        old.write("$WEBVIEW/Default/Cookies", "default")
        old.write("$WEBVIEW/Profile 1/Cookies", "bank")
        old.write("$WEBVIEW/Profile 1/Cookies-journal", "journal")
        old.write("$WEBVIEW/Profile 1/Local Storage/leveldb/000003.log", "token")
        old.write("$WEBVIEW/Profile 1/Local Storage/leveldb/LOCK", "")
        old.write("$WEBVIEW/Profile 1/WebStorage/1/CacheStorage/x", "cache")
        old.write("$WEBVIEW/Profile 1/WebStorage/1/IndexedDB/x", "db")
        old.write("$WEBVIEW/Profile 1/GPUCache/x", "cache")
        old.write("$WEBVIEW/Profile 2/Cookies", "secret")
        old.write("$WEBVIEW/pref_store", webViewSettings("pwa_a" to "Profile 1", "pwa_incognito_b" to "Profile 2"))
        old.write("$GECKO/profiles.ini", "[Profile0]\nName=default\nPath=abc.default\n")
        old.write("$OLD_PROFILE/cookies.sqlite", "gecko")
        old.write("$OLD_PROFILE/cookies.sqlite-wal", "wal")
        old.write("$OLD_PROFILE/cookies.sqlite-shm", "shm")
        old.write("$OLD_PROFILE/prefs.js", "device")
        old.write("$OLD_PROFILE/$SITE/ls/data.sqlite", "token")
        old.write("$OLD_PROFILE/$SITE/cache/x", "cache")
        old.write("$OLD_PROFILE/storage/default/https+++a.com^privateBrowsingId=1/ls/data.sqlite", "secret")
        old.write("$OLD_PROFILE/storage/default/moz-extension+++1/idb/x", "add-on")
        createSiteList(File(old, "$OLD_PROFILE/storage.sqlite"))
    }

    @Test
    fun `only sign-ins are saved and nothing incognito`() = runTest {
        assertEquals(
            setOf(
                "webview/pref_store",
                "webview/Default/Cookies",
                "webview/Profile 1/Cookies",
                "webview/Profile 1/Cookies-journal",
                "webview/Profile 1/Local Storage/leveldb/000003.log",
                "webview/Profile 1/WebStorage/1/IndexedDB/x",
                "gecko/cookies.sqlite",
                "gecko/cookies.sqlite-wal",
                "gecko/storage.sqlite",
                "gecko/$SITE/ls/data.sqlite",
            ),
            save().keys.map { it.removePrefix("websites/") }.toSet(),
        )
        val settings = JSONObject(save().getValue("websites/webview/pref_store").decodeToString())
        assertEquals(setOf("profile"), settings.keys().asSequence().toSet())
        assertEquals(1, settings.getJSONObject("profile").getJSONArray("list").length())
    }

    @Test
    fun `sign-ins come to a new device`() = runTest {
        stage(save())
        assertFalse("nothing changes while the app runs", File(new, WEBVIEW).exists())
        assertTrue(restore().apply())

        assertEquals("bank", new.read("$WEBVIEW/Profile 1/Cookies"))
        assertEquals("pwa_a", JSONObject(new.read("$WEBVIEW/pref_store")!!)
            .getJSONObject("profile").getJSONArray("list").getJSONObject(0).getString("name"))
        val profile = WebsiteFiles(new).geckoProfile!!
        assertEquals("gecko", profile.read("cookies.sqlite"))
        assertEquals("token", profile.read("$SITE/ls/data.sqlite"))
        assertEquals("the folders count, not the list", 0, readValid(File(profile, "storage.sqlite")))
        assertFalse(restore().isWaiting)
        assertFalse(restore().apply())
    }

    @Test
    fun `sign-ins replace the ones on this device and the ad blocker stays`() = runTest {
        haveOtherData()
        stage(save())
        restore().apply()

        assertNull(new.read("$WEBVIEW/Profile 7/Cookies"))
        assertNull(new.read("cache/WebView/Profile 1/x"))
        assertEquals("gecko", new.read("$NEW_PROFILE/cookies.sqlite"))
        assertNull(new.read("$NEW_PROFILE/cookies.sqlite-shm"))
        assertNull(new.read("$NEW_PROFILE/storage/default/https+++other.com/ls/data.sqlite"))
        assertEquals("add-on", new.read("$NEW_PROFILE/storage/default/moz-extension+++1/idb/x"))
        assertEquals("add-on", new.read("$NEW_PROFILE/extensions/x.xpi"))
    }

    @Test
    fun `a start that was killed half way is finished by the next one`() = runTest {
        haveOtherData()
        stage(save())
        // The old data is gone and one of the new files is in place already.
        val staged = File(new, "${WebsiteDataRestore.PATH}/gecko")
        File(new, NEW_PROFILE).listFiles()!!.filter { it.name.startsWith("cookies.sqlite") }.forEach { it.delete() }
        File(staged, "cookies.sqlite").renameTo(File(new, "$NEW_PROFILE/cookies.sqlite"))
        new.write("${WebsiteDataRestore.PATH}/cleared", "")
        File(new, WEBVIEW).deleteRecursively()
        File(new, "${WebsiteDataRestore.PATH}/webview").renameTo(File(new, WEBVIEW))

        restore().apply()
        assertEquals("bank", new.read("$WEBVIEW/Profile 1/Cookies"))
        assertEquals("gecko", new.read("$NEW_PROFILE/cookies.sqlite"))
        assertEquals("token", new.read("$NEW_PROFILE/$SITE/ls/data.sqlite"))
    }

    @Test
    fun `a restore that did not finish changes nothing`() = runTest {
        haveOtherData()
        restore().begin()
        restore().add("webview/Default/Cookies", ByteArrayInputStream(byteArrayOf(1)))
        assertFalse(restore().apply())
        assertEquals("other", new.read("$WEBVIEW/Profile 7/Cookies"))
        assertFalse(File(new, WebsiteDataRestore.PATH).exists())
    }

    @Test
    fun `a backup cannot write outside of its folder`() {
        restore().begin()
        restore().add("../../escaped", ByteArrayInputStream(byteArrayOf(1)))
        assertNull(new.read("escaped"))
    }

    private fun haveOtherData() {
        new.write("$WEBVIEW/Profile 7/Cookies", "other")
        new.write("cache/WebView/Profile 1/x", "cache")
        new.write("$GECKO/profiles.ini", "[Profile0]\nPath=xyz.default\n")
        new.write("$NEW_PROFILE/cookies.sqlite", "other")
        new.write("$NEW_PROFILE/cookies.sqlite-shm", "other")
        new.write("$NEW_PROFILE/storage/default/https+++other.com/ls/data.sqlite", "other")
        new.write("$NEW_PROFILE/storage/default/moz-extension+++1/idb/x", "add-on")
        new.write("$NEW_PROFILE/extensions/x.xpi", "add-on")
    }

    private suspend fun save(): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { WebsiteDataSaver(WebsiteFiles(old), File(old, "cache/work")).save(it) }
        val zip = ZipInputStream(out.toByteArray().inputStream())
        return generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
    }

    private fun stage(entries: Map<String, ByteArray>) {
        restore().begin()
        entries.forEach { (name, bytes) -> restore().add(name.removePrefix("websites/"), bytes.inputStream()) }
        restore().finish()
    }

    private fun restore() = WebsiteDataRestore(File(new, WebsiteDataRestore.PATH), WebsiteFiles(new))

    private fun webViewSettings(vararg profiles: Pair<String, String>): String {
        val list = JSONArray(profiles.map { (name, path) -> JSONObject().put("name", name).put("path", path) })
        return JSONObject().put("profile", JSONObject().put("counter", 2).put("list", list)).put("device", 1).toString()
    }

    private fun createSiteList(file: File) = SQLiteDatabase.openOrCreateDatabase(file, null).use {
        it.execSQL("CREATE TABLE cache (valid INTEGER, build_id TEXT)")
        it.execSQL("INSERT INTO cache VALUES (1, 'x')")
    }

    private fun readValid(file: File) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT valid FROM cache", null).use { it.moveToFirst(); it.getInt(0) }
    }

    private fun File.write(path: String, text: String) = File(this, path).run {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun File.read(path: String): String? = File(this, path).takeIf { it.exists() }?.readText()

    private companion object {
        const val WEBVIEW = "app_webview"
        const val GECKO = "files/mozilla"
        const val OLD_PROFILE = "$GECKO/abc.default"
        const val NEW_PROFILE = "$GECKO/xyz.default"
        const val SITE = "storage/default/https+++bank.com^geckoViewUserContextId=gvctx61"
    }
}
