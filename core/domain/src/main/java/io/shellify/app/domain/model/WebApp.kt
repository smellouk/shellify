package io.shellify.app.domain.model

import java.util.UUID

data class WebApp(
    val id: Long = 0,
    val name: String,
    val url: String,
    val iconSource: IconSource? = null,
    val themeColor: String? = null,
    val backgroundColor: String? = null,
    val description: String? = null,
    val categoryId: Long? = null,
    /** Stable UUID used as the WebView profile name and isolation key. Never changes after creation. */
    val isolationId: String = UUID.randomUUID().toString(),
    // Fullscreen
    val isFullscreen: Boolean = false,
    val fullscreenShowStatusBar: Boolean = false,
    val fullscreenShowNavBar: Boolean = false,
    val fullscreenShowTopToolbar: Boolean = false,
    // Ad blocking
    val adBlockEnabled: Boolean = true,
    val adBlockAllowUserToggle: Boolean = false,
    val adBlockCustomRules: List<String> = emptyList(),
    // Translation
    val translateEnabled: Boolean = false,
    val translateTarget: TranslateLanguage = TranslateLanguage.ENGLISH,
    val autoTranslateOnLoad: Boolean = true,
    // Browser
    /** null follows the global default from Settings; see [effectiveUaMode]. */
    val uaMode: UserAgentMode? = null,
    val engineType: EngineType = EngineType.SYSTEM_WEBVIEW,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    // Security
    val lockType: LockType = LockType.NONE,
    val wipeOnFailedAttempts: Boolean = false,
    // Launcher shortcut
    val hasLauncherShortcut: Boolean = false,
    // Control center
    val showControlCenter: Boolean = true,
    // Notifications
    val notificationPermission: NotificationPermission = NotificationPermission.NOT_ASKED,
    val dndStartHour: Int = -1,
    val dndEndHour: Int = -1,
    val backgroundNotificationsEnabled: Boolean = false,
    val swipeToRefreshEnabled: Boolean = true,
    /** Keeps the sound of this app playing while the screen is off or another app is in front. */
    val backgroundAudioEnabled: Boolean = false,
    /** Floats a playing full screen video over other apps when the user leaves. Never for a [isPrivate] app. */
    val pictureInPictureEnabled: Boolean = false,
    // Display
    /** In percent, on top of the text size of the phone. */
    val textSizePercent: Int = DEFAULT_TEXT_SIZE_PERCENT,
    val pageTheme: PageTheme = PageTheme.AUTO,
    // Privacy
    val stealthMode: Boolean = false,
    val cookieAutoWipe: Boolean = false,
    val alwaysIncognito: Boolean = false,
    val trackerBlockingEnabled: Boolean = false,
    /** Lets this app load pages over plain HTTP; see [isPlainHttpBlocked]. */
    val allowHttp: Boolean = false,
    // Tor
    val useTor: Boolean = false,
    val preserveTorIdentity: Boolean = false,
    /** The only way this app may reach the internet, or null for none. Excludes [useTor]. */
    val customProxy: CustomProxy? = null,
) {
    /** On-disk path: Path → path, SvgIcon → renderedPath, else null. */
    val iconPath: String?
        get() = when (val s = iconSource) {
            is IconSource.Path -> s.path
            is IconSource.SvgIcon -> s.renderedPath
            null -> null
        }
}

/**
 * True if notifications must not tell what this app shows, or that it is in use. A proxy alone does not count:
 * it says how an app connects, not that its use is secret.
 */
val WebApp.isPrivate: Boolean get() = lockType != LockType.NONE || alwaysIncognito || useTor

fun WebApp.effectiveUaMode(globalDefault: UserAgentMode): UserAgentMode = uaMode ?: globalDefault

const val DEFAULT_TEXT_SIZE_PERCENT = 100

/** The text sizes offered for an app, in percent. */
val TEXT_SIZE_CHOICES = listOf(50, 75, 90, DEFAULT_TEXT_SIZE_PERCENT, 110, 125, 150, 175, 200)

/** How the pages of an app look: [AUTO] follows the phone, [DARK] also darkens websites that have no dark theme. */
enum class PageTheme { AUTO, LIGHT, DARK }

enum class LockType { NONE, PASSWORD, SYSTEM }

enum class UserAgentMode(private val template: String?) {
    /** The engine's own one. */
    DEFAULT(null),
    CHROME_MOBILE(
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROME_VERSION.0.0.0 Mobile Safari/537.36"
    ),
    CHROME_DESKTOP(
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROME_VERSION.0.0.0 Safari/537.36"
    ),
    SAFARI_MOBILE(
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
    );

    /**
     * The user agent to send, or null for the engine's own one. [chromeVersion] is the major version of the
     * installed Chromium: websites such as YouTube stop working when it is not the real one.
     */
    fun uaString(chromeVersion: Int?): String? =
        template?.replace(CHROME_VERSION, (chromeVersion ?: FALLBACK_CHROME_VERSION).toString())
}

private const val CHROME_VERSION = "{chrome}"

// Only for a device whose WebView does not tell its version.
private const val FALLBACK_CHROME_VERSION = 159

enum class TranslateLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    CHINESE("zh", "Chinese (Simplified)"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    JAPANESE("ja", "Japanese"),
    KOREAN("ko", "Korean"),
    PORTUGUESE("pt", "Portuguese"),
    RUSSIAN("ru", "Russian"),
    ARABIC("ar", "Arabic"),
    HINDI("hi", "Hindi"),
    ITALIAN("it", "Italian"),
    DUTCH("nl", "Dutch"),
    TURKISH("tr", "Turkish"),
    POLISH("pl", "Polish"),
    VIETNAMESE("vi", "Vietnamese"),
    THAI("th", "Thai"),
    INDONESIAN("id", "Indonesian"),
}
