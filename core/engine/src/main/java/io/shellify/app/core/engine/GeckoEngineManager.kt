package io.shellify.app.core.engine

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.UiThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume

sealed class GeckoInstallState {
    data object NotInstalled : GeckoInstallState()
    data class Downloading(val progress: Float, val message: String) : GeckoInstallState()
    data object Installing : GeckoInstallState()
    data class Installed(val verified: Boolean) : GeckoInstallState()
    data class Error(val message: String) : GeckoInstallState()
}

class GeckoEngineManager(private val context: Context) {

    companion object {
        private const val TAG = "GeckoEngineManager"
        private const val PREFS_NAME = "gecko_engine"
        private const val KEY_INSTALLED = "installed"
        private const val KEY_VERSION = "version"
        private const val KEY_VERIFIED = "sha256_verified"
        private const val KEY_SHA256 = "sha256_hash"

        // Where GeckoView keeps its browser profile, below filesDir.
        internal const val GECKO_PROFILE_DIR = "mozilla"

        // The answers have no flag of their own. SITE_SETTINGS has them, but would delete the permissions too.
        private const val CLEAR_CERTIFICATE_ANSWERS =
            StorageController.ClearFlags.SITE_SETTINGS and StorageController.ClearFlags.PERMISSIONS.inv()

        const val GECKO_VERSION = "140.0.20250707120347"
        private const val MAVEN_BASE = "https://maven.mozilla.org/maven2/org/mozilla/geckoview"
        internal val SAFE_BROWSING_UPDATE_PREFS = listOf(
            "browser.safebrowsing.features.malware.update",
            "browser.safebrowsing.features.phishing.update",
        )

        // Gecko's default source, Remote Settings, has no tracking lists for the release 140.0: Mozilla's
        // entries end at 140.0a1 and go on with 141.0a1. Without lists, tracking protection blocks nothing.
        // This older Mozilla service still has them. Try the default again when GeckoView is updated.
        private const val TRACKING_LISTS_PREF = "browser.safebrowsing.provider.mozilla.updateURL"
        private const val TRACKING_LISTS_URL =
            "https://shavar.services.mozilla.com/downloads?client=SAFEBROWSING_ID&appver=%MAJOR_VERSION%&pver=2.2"

        private val ABI_ARTIFACT = mapOf(
            "arm64-v8a" to "geckoview-arm64-v8a",
            "armeabi-v7a" to "geckoview-armeabi-v7a",
            "x86_64" to "geckoview-x86_64",
            "x86" to "geckoview-x86",
        )

        // SHA-256 of the AAR for each ABI at GECKO_VERSION, fetched from maven.mozilla.org
        private val KNOWN_SHA256 = mapOf(
            "arm64-v8a" to "ac09410e56d92310a05df56df4eeafbfbcf82243dc66a214b788e2a1b413fa45",
            "armeabi-v7a" to "34aefeb7a5400a4cec4475d41ee6f231c50f1cd04dd5c82ea550ffa96fffaebf",
            "x86_64" to "d294025a1c5c8d293677f8a645ff8a39edff3124c53f301917bc02b69e36f612",
            "x86" to "eec957f0b8242588a846a60e59a524d1fc25adedcd7b520399bfc9da2dfe1409",
        )

        /** True when the libraries of exactly [GECKO_VERSION] are on disk. */
        internal fun isInstalled(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_INSTALLED, false)) return false
            if (prefs.getString(KEY_VERSION, null) != GECKO_VERSION) return false
            return libsDir(context).listFiles()?.any { it.extension == "so" } == true
        }

        internal fun libsDir(context: Context): File =
            File(context.filesDir, "gecko_engine/lib/${GeckoLibraries.processAbi()}")
    }

    // GeckoView enforces exactly ONE GeckoRuntime per process; a second GeckoRuntime.create()
    // throws IllegalStateException. A single runtime is created lazily on first use and reused for
    // every subsequent call.
    @Volatile private var runtime: GeckoRuntime? = null

    // Override in tests to supply mock GeckoRuntime instances without calling GeckoRuntime.create().
    internal var runtimeFactory: () -> GeckoRuntime = ::buildRuntime

    /** The optional ad blocker add-ons, which live in the runtime and so serve all Gecko apps at once. */
    val adBlockAddons = AdBlockAddonManager(
        store = GeckoAdBlockAddonStore(::getRuntime),
        record = AdBlockAddonPreferences(context),
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob()),
    )

    /** Whether the runtime's traffic goes through Tor. Tor sessions must enter it before they open. */
    var torRouting = GeckoTorRouting().also { it.guard = adBlockAddons }
        internal set

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        // Never go from HTTPS to plain HTTP, which Android allows for the whole app.
        .followSslRedirects(false)
        .build()

    private val _installState = MutableStateFlow<GeckoInstallState>(
        if (isInstalled()) GeckoInstallState.Installed(
            verified = prefs.getBoolean(
                KEY_VERIFIED,
                false
            )
        )
        else GeckoInstallState.NotInstalled
    )
    val installState: StateFlow<GeckoInstallState> = _installState.asStateFlow()

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var _safeBrowsingEnabled: Boolean = false

    fun isSafeBrowsingEnabled(): Boolean = _safeBrowsingEnabled

    fun applySafeBrowsing(enabled: Boolean) {
        _safeBrowsingEnabled = enabled
        val current = runtime ?: return
        val level = if (enabled) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE
        current.settings.contentBlocking.setSafeBrowsing(level)
        updateSafeBrowsingLists(enabled)
    }

    // GeckoView keeps Google's lists up to date even when the check itself is off, so it would contact
    // Google at every start. Default branch: Gecko starts from its own values next time.
    private fun updateSafeBrowsingLists(isEnabled: Boolean) {
        SAFE_BROWSING_UPDATE_PREFS.forEach {
            GeckoPreferenceController.setGeckoPref(it, isEnabled, GeckoPreferenceController.PREF_BRANCH_DEFAULT)
        }
    }

    fun isInstalled(): Boolean = isInstalled(context)

    fun getInstalledVersion(): String? = prefs.getString(KEY_VERSION, null)
    fun getInstalledSha256(): String? = prefs.getString(KEY_SHA256, null)

    fun getInstalledSizeMb(): Int {
        val dir = File(context.filesDir, "gecko_engine")
        if (!dir.exists()) return 0
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024 * 1024)).toInt()
    }

    // ── GeckoRuntime lifecycle ─────────────────────────────────────────────────

    /**
     * Returns the single [GeckoRuntime] for this process.
     *
     * GeckoView allows exactly ONE [GeckoRuntime] per process; calling [GeckoRuntime.create] a
     * second time throws [IllegalStateException]. The runtime is created lazily on first call and
     * reused thereafter.
     *
     * This never changes how traffic is routed: that is up to [torRouting], because the route is
     * shared by all sessions and must not depend on which app happened to ask for the runtime last.
     */
    fun getRuntime(): GeckoRuntime {
        // Fast path: return the existing runtime without taking the lock.
        runtime?.let { return it }
        // Slow path: serialize creation so GeckoRuntime.create() is called at most once.
        return synchronized(this) {
            runtime ?: runtimeFactory().also {
                runtime = it
                torRouting.onRuntimeCreated()
            }
        }
    }

    private fun buildRuntime(): GeckoRuntime {
        val safeBrowsingLevel = if (_safeBrowsingEnabled) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    // Without the list of social networks: it holds the scripts of "Sign in with Facebook".
                    .antiTracking(ContentBlocking.AntiTracking.AD or ContentBlocking.AntiTracking.ANALYTIC)
                    .safeBrowsing(safeBrowsingLevel)
                    // Refusing the cookies of trackers would apply to all apps, whatever their ad-block switch says.
                    // With the switch on, requests to trackers are blocked anyway.
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                    .build()
            )
            .build()
        return GeckoRuntime.create(context.applicationContext, settings)
            .also {
                PasskeySupport.configureGecko(PasskeySupport.isAvailable(context))
                updateSafeBrowsingLists(_safeBrowsingEnabled)
                GeckoCertificatePromptDelegate.configureGecko()
                // Default branch: it is not saved in the profile, so a later release can drop it again.
                GeckoPreferenceController.setGeckoPref(
                    TRACKING_LISTS_PREF,
                    TRACKING_LISTS_URL,
                    GeckoPreferenceController.PREF_BRANCH_DEFAULT,
                )
            }
    }


    /**
     * Lets Gecko write everything to disk and quit. It cannot be started again, so the process must end
     * right afterwards, if Gecko does not end it by itself.
     */
    @MainThread
    suspend fun shutdown() {
        val current = runtime ?: return
        suspendCancellableCoroutine { done ->
            current.delegate = GeckoRuntime.Delegate { if (done.isActive) done.resume(Unit) }
            current.shutdown()
        }
    }

    // ── Download & install ────────────────────────────────────────────────────

    suspend fun downloadAndInstall(): Boolean =
        withContext(Dispatchers.IO) {
            cancelRequested = false
            val abi = GeckoLibraries.processAbi()
                .takeIf { it in ABI_ARTIFACT } ?: "arm64-v8a"
            val artifact = ABI_ARTIFACT[abi]!!
            val url = "$MAVEN_BASE/$artifact/$GECKO_VERSION/$artifact-$GECKO_VERSION.aar"
            Log.i(TAG, "Downloading GeckoView from $url")

            try {
                _installState.value = GeckoInstallState.Downloading(0f, "Connecting…")
                val tempAar = File(context.cacheDir, "geckoview_temp.aar")

                val ok = downloadFile(url, tempAar) { p ->
                    if (!cancelRequested)
                        _installState.value =
                            GeckoInstallState.Downloading(p * 0.85f, "Downloading…")
                }

                if (cancelRequested) {
                    tempAar.delete()
                    _installState.value = GeckoInstallState.NotInstalled
                    return@withContext false
                }
                if (!ok) {
                    tempAar.delete()
                    _installState.value = GeckoInstallState.Error("Download failed")
                    return@withContext false
                }

                // ── Integrity verification ────────────────────────────────────────
                _installState.value = GeckoInstallState.Downloading(0.9f, "Verifying…")
                val expectedHash = KNOWN_SHA256.getValue(abi)
                val actualHash = sha256(tempAar)
                if (actualHash != expectedHash) {
                    Log.e(TAG, "SHA-256 mismatch! expected=$expectedHash actual=$actualHash")
                    tempAar.delete()
                    _installState.value =
                        GeckoInstallState.Error("Integrity check failed: download may be corrupted or tampered")
                    return@withContext false
                }
                Log.i(TAG, "SHA-256 verified: $actualHash")

                _installState.value = GeckoInstallState.Installing
                val extracted = extractSoFiles(tempAar, abi)
                tempAar.delete()

                if (!extracted) {
                    _installState.value =
                        GeckoInstallState.Error("Extraction failed, no .so files found in AAR")
                    return@withContext false
                }

                // Written before going on: Gecko's own processes read it to decide what to load.
                prefs.edit()
                    .putBoolean(KEY_INSTALLED, true)
                    .putString(KEY_VERSION, GECKO_VERSION)
                    .putBoolean(KEY_VERIFIED, true)
                    .putString(KEY_SHA256, expectedHash)
                    .commit()
                _installState.value = GeckoInstallState.Installed(verified = true)
                Log.i(TAG, "GeckoView installed successfully (ABI=$abi)")
                true
            } catch (e: CancellationException) {
                _installState.value = GeckoInstallState.NotInstalled
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Install failed", e)
                _installState.value = GeckoInstallState.Error(e.message ?: "Unknown error")
                false
            }
        }

    /**
     * Clears everything stored for [isolationId]. Only a running Gecko can do that, so it is started
     * when this process has not used it yet: "Clear data" is mostly tapped without opening the app
     * first, and skipping it would leave the login on disk.
     */
    @UiThread
    fun clearDataForContext(isolationId: String) {
        try {
            val rt = runtime ?: startRuntimeForStoredData() ?: return
            rt.storageController.clearDataForSessionContext(isolationId)
        } catch (e: Exception) {
            Log.w(TAG, "clearDataForContext failed: ${e.message}")
        }
    }

    /**
     * Makes Gecko ask again when a site wants a client certificate. Gecko keeps every answer, also
     * "none", but only until the process ends, so there is nothing to forget without a runtime.
     *
     * For all sites at once, because clearing one host leaves out the answers given in private mode.
     */
    @UiThread
    fun forgetClientCertificates() {
        try {
            runtime?.storageController?.clearData(CLEAR_CERTIFICATE_ANSWERS)
        } catch (e: Exception) {
            Log.w(TAG, "forgetClientCertificates failed: ${e.message}")
        }
    }

    // Null when no page was ever opened in Gecko: there is nothing to clear.
    private fun startRuntimeForStoredData(): GeckoRuntime? {
        if (!isInstalled() || !File(context.filesDir, GECKO_PROFILE_DIR).exists()) return null
        return getRuntime()
    }

    fun cancelDownload() {
        cancelRequested = true
    }

    fun uninstall() {
        File(context.filesDir, "gecko_engine").deleteRecursively()
        prefs.edit().remove(KEY_INSTALLED).remove(KEY_VERSION).remove(KEY_VERIFIED)
            .remove(KEY_SHA256).apply()
        _installState.value = GeckoInstallState.NotInstalled
        runtime?.let {
            try { it.shutdown() } catch (_: Exception) { }
        }
        runtime = null
        Log.i(TAG, "GeckoView uninstalled")
    }

    // ── File helpers ──────────────────────────────────────────────────────────

    private fun getLibsDir(): File = libsDir(context).also { it.mkdirs() }

    private fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit): Boolean {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        // Wrap response in .use{} so the connection is always returned to OkHttp's pool,
        // including on error paths. Without this the socket leaks on !isSuccessful (CR-07).
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.e(TAG, "HTTP ${response.code} for $url")
                return@use false
            }
            val body = response.body ?: return@use false
            val total = body.contentLength()
            var read = 0L
            val buf = ByteArray(8192)
            FileOutputStream(dest).use { out ->
                body.byteStream().use { input ->
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        if (cancelRequested) return@use false
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress(read.toFloat() / total)
                    }
                }
            }
            dest.exists() && dest.length() > 0
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        file.inputStream().use { input ->
            var n: Int
            while (input.read(buf).also { n = it } != -1) digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extractSoFiles(aarFile: File, abi: String): Boolean {
        val outDir = getLibsDir()
        // Libraries left from another GeckoView version would be loaded too.
        outDir.listFiles()?.forEach { it.delete() }
        val prefix = "jni/$abi/"
        var count = 0
        ZipInputStream(aarFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.startsWith(prefix) && entry.name.endsWith(".so")) {
                    val name = entry.name.substringAfterLast("/")
                    FileOutputStream(File(outDir, name)).use { zis.copyTo(it) }
                    Log.d(TAG, "Extracted $name")
                    count++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        Log.i(TAG, "Extracted $count .so files")
        return count > 0
    }
}
