package io.shellify.app.data.mapper

import io.shellify.app.data.local.entity.WebAppEntity
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.IconSource
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.TEXT_SIZE_CHOICES
import io.shellify.app.domain.model.TranslateLanguage
import io.shellify.app.domain.model.UserAgentMode
import io.shellify.app.domain.model.WebApp

fun WebAppEntity.toDomain(): WebApp = WebApp(
    id = id,
    name = name,
    url = url,
    iconSource = iconSource ?: IconSource.fromLegacyPath(iconPath),
    themeColor = themeColor,
    backgroundColor = backgroundColor,
    description = description,
    categoryId = categoryId,
    isolationId = isolationId,
    isFullscreen = isFullscreen,
    fullscreenShowStatusBar = fullscreenShowStatusBar,
    fullscreenShowNavBar = fullscreenShowNavBar,
    fullscreenShowTopToolbar = fullscreenShowTopToolbar,
    adBlockEnabled = adBlockEnabled,
    adBlockAllowUserToggle = adBlockAllowUserToggle,
    adBlockCustomRules = adBlockCustomRules.split("\n").filter { it.isNotBlank() },
    translateEnabled = translateEnabled,
    translateTarget = TranslateLanguage.entries.find { it.code == translateTarget }
        ?: TranslateLanguage.ENGLISH,
    autoTranslateOnLoad = autoTranslateOnLoad,
    uaMode = uaModeFromColumn(uaMode),
    engineType = runCatching { EngineType.valueOf(engineType) }.getOrDefault(EngineType.SYSTEM_WEBVIEW),
    createdAt = createdAt,
    updatedAt = updatedAt,
    lockType = runCatching { LockType.valueOf(lockType) }.getOrDefault(LockType.NONE),
    wipeOnFailedAttempts = wipeOnFailedAttempts,
    hasLauncherShortcut = hasLauncherShortcut,
    showControlCenter = showControlCenter,
    notificationPermission = runCatching {
        NotificationPermission.valueOf(notificationPermission)
    }.getOrDefault(NotificationPermission.NOT_ASKED),
    dndStartHour = dndStartHour,
    dndEndHour = dndEndHour,
    backgroundNotificationsEnabled = backgroundNotificationsEnabled,
    swipeToRefreshEnabled = swipeToRefreshEnabled,
    backgroundAudioEnabled = backgroundAudioEnabled,
    pictureInPictureEnabled = pictureInPictureEnabled,
    textSizePercent = textSizePercent.coerceIn(TEXT_SIZE_CHOICES.first(), TEXT_SIZE_CHOICES.last()),
    pageTheme = PageTheme.entries.find { it.name == pageTheme } ?: PageTheme.AUTO,
    stealthMode = stealthMode,
    cookieAutoWipe = cookieAutoWipe,
    alwaysIncognito = alwaysIncognito,
    trackerBlockingEnabled = trackerBlockingEnabled,
    allowHttp = allowHttp,
    useTor = useTor,
    preserveTorIdentity = preserveTorIdentity,
    customProxy = customProxyFromColumns(),
)

fun WebApp.toEntity(): WebAppEntity = WebAppEntity(
    id = id,
    name = name,
    url = url,
    iconPath = iconPath,  // kept for legacy column; iconSource is the source of truth
    iconSource = iconSource,
    themeColor = themeColor,
    backgroundColor = backgroundColor,
    description = description,
    categoryId = categoryId,
    isolationId = isolationId,
    isFullscreen = isFullscreen,
    fullscreenShowStatusBar = fullscreenShowStatusBar,
    fullscreenShowNavBar = fullscreenShowNavBar,
    fullscreenShowTopToolbar = fullscreenShowTopToolbar,
    adBlockEnabled = adBlockEnabled,
    adBlockAllowUserToggle = adBlockAllowUserToggle,
    adBlockCustomRules = adBlockCustomRules.joinToString("\n"),
    translateEnabled = translateEnabled,
    translateTarget = translateTarget.code,
    autoTranslateOnLoad = autoTranslateOnLoad,
    uaMode = uaModeToColumn(uaMode),
    engineType = engineType.name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lockType = lockType.name,
    wipeOnFailedAttempts = wipeOnFailedAttempts,
    hasLauncherShortcut = hasLauncherShortcut,
    showControlCenter = showControlCenter,
    notificationPermission = notificationPermission.name,
    dndStartHour = dndStartHour,
    dndEndHour = dndEndHour,
    backgroundNotificationsEnabled = backgroundNotificationsEnabled,
    swipeToRefreshEnabled = swipeToRefreshEnabled,
    backgroundAudioEnabled = backgroundAudioEnabled,
    pictureInPictureEnabled = pictureInPictureEnabled,
    textSizePercent = textSizePercent,
    pageTheme = pageTheme.name,
    stealthMode = stealthMode,
    cookieAutoWipe = cookieAutoWipe,
    alwaysIncognito = alwaysIncognito,
    trackerBlockingEnabled = trackerBlockingEnabled,
    allowHttp = allowHttp,
    useTor = useTor,
    preserveTorIdentity = preserveTorIdentity,
    customProxyType = customProxy?.type?.name ?: NO_PROXY,
    customProxyHost = customProxy?.host,
    customProxyPort = customProxy?.port,
    customProxyUsername = customProxy?.username,
    customProxyPassword = customProxy?.password,
)

// Before the per-app selector existed every row was saved as CHROME_MOBILE without the user ever
// choosing it, so that value means "follow the global default". An explicit choice of Chrome mobile
// gets its own name; this keeps the schema, and older backups, unchanged.
private const val UA_FOLLOW_GLOBAL = "CHROME_MOBILE"
private const val UA_CHROME_MOBILE_CHOSEN = "CHROME_MOBILE_CHOSEN"

private fun uaModeFromColumn(value: String): UserAgentMode? = when (value) {
    UA_FOLLOW_GLOBAL -> null
    UA_CHROME_MOBILE_CHOSEN -> UserAgentMode.CHROME_MOBILE
    else -> UserAgentMode.entries.find { it.name == value }
}

private fun uaModeToColumn(mode: UserAgentMode?): String = when (mode) {
    null -> UA_FOLLOW_GLOBAL
    UserAgentMode.CHROME_MOBILE -> UA_CHROME_MOBILE_CHOSEN
    else -> mode.name
}

private const val NO_PROXY = "NONE"
private const val INVALID_PORT = 0

// Anything but a clear "none" is a proxy. A value that cannot be used makes it an invalid one, so the app is refused
// instead of connecting directly.
private fun WebAppEntity.customProxyFromColumns(): CustomProxy? {
    if (customProxyType == NO_PROXY) return null
    val type = ProxyType.entries.find { it.name == customProxyType }
    return CustomProxy(
        type = type ?: ProxyType.SOCKS5,
        host = customProxyHost.orEmpty().takeIf { type != null }.orEmpty(),
        port = customProxyPort ?: INVALID_PORT,
        username = customProxyUsername,
        password = customProxyPassword,
    )
}
