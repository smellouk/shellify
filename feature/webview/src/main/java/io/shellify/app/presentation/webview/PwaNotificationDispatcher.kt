package io.shellify.app.presentation.webview

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.shellify.app.domain.model.NotificationChannelId
import io.shellify.app.domain.model.NotificationPermission
import io.shellify.app.domain.model.PwaNotification
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.model.isPrivate
import io.shellify.app.domain.usecase.CountNotificationsTodayUseCase
import io.shellify.app.domain.usecase.GetCategoryByIdUseCase
import io.shellify.app.domain.usecase.IsDndActiveUseCase
import io.shellify.app.domain.usecase.SaveNotificationUseCase
import io.shellify.core.ui.R
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.UUID

class PwaNotificationDispatcher(
    private val context: Context,
    private val isGlobalNotificationsEnabled: () -> Boolean = { true },
    private val isDndActive: IsDndActiveUseCase,
    private val saveNotification: SaveNotificationUseCase,
    private val countToday: CountNotificationsTodayUseCase,
    private val getCategoryById: GetCategoryByIdUseCase? = null,
    // An open page and the background session keep an older copy of their app, from before a lock was set, say.
    private val isPrivateNow: suspend (WebApp) -> Boolean = { it.isPrivate },
    private val notificationManagerProvider: (Context) -> NotificationManagerCompat = { NotificationManagerCompat.from(it) },
    private val checkPostPermission: (Context) -> Boolean = { ctx ->
        android.os.Build.VERSION.SDK_INT < POST_NOTIFICATIONS_SDK_INT ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    },
    // Injected for testability: Robolectric library module tests cannot resolve cross-module resource IDs
    private val channelNameProvider: (appName: String) -> String = { name ->
        context.getString(R.string.notification_channel_name, name)
    },
    private val channelDescProvider: (appName: String) -> String = { name ->
        context.getString(R.string.notification_channel_description, name)
    },
    private val tapIntentProvider: (appId: Long) -> PendingIntent? = { appId ->
        runCatching {
            PendingIntent.getActivity(
                context,
                (appId and 0x7FFFFFFFL).toInt(), // mask to positive Int range: Long IDs can overflow
                WebViewActivity.launchIntent(context, appId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    },
) {

    // Keeps a close behind the notification it belongs to: posting one waits for the database.
    private val order = Mutex()

    private val smallIcon: Int get() = R.drawable.ic_app_logo_fg

    private val isNightMode: Boolean
        get() = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    sealed interface DispatchResult {
        data class Posted(val notificationTag: String) : DispatchResult
        sealed interface Dropped : DispatchResult {
            data object GloballyDisabled : Dropped
            data object PermissionDenied : Dropped
            data object NotAsked : Dropped
            data object DndActive : Dropped
            data object RateLimited : Dropped
            data object OsPermissionMissing : Dropped
        }
    }

    companion object {
        /** All notifications of sites share this id. Android tells them apart by [notificationTag]. */
        const val NOTIFICATION_ID = 1

        const val RATE_LIMIT_PER_DAY = 100
        const val MAX_TITLE_LEN = 256
        const val MAX_BODY_LEN = 1024
        const val MAX_ICON_LEN = 2048
        private const val GROUP_PREFIX = "pwa_group_cat_"
        private const val GROUP_ID_DEFAULT = "pwa_group_cat_default"

        fun channelId(isolationId: String) = NotificationChannelId.forApp(isolationId)

        /**
         * The Android tag of the notification that app [appId] shows under [siteTag]. It follows from both
         * alone, so nothing has to be remembered: a notification can still be replaced or closed after the
         * process was restarted. Hashed because a site may choose a tag of any length.
         */
        fun notificationTag(appId: Long, siteTag: String): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(siteTag.toByteArray())
            return "web:$appId:" + hash.joinToString("") { "%02x".format(it) }
        }

        private const val TAG = "PwaNotifDispatcher"
        @Suppress("MagicNumber")
        private const val POST_NOTIFICATIONS_SDK_INT = 33
        @Suppress("MagicNumber")
        private const val LARGE_ICON_MAX_PX = 256
    }

    private fun loadScaledBitmap(path: String): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        val raw = maxOf(opts.outWidth, opts.outHeight)
        if (raw <= 0) return null
        opts.inSampleSize = generateSequence(1) { it * 2 }.first { raw / it <= LARGE_ICON_MAX_PX }
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(path, opts)
    }

    private fun NotificationCompat.Builder.showContent(title: String, body: String, iconPath: String?) {
        iconPath?.let { path -> runCatching { loadScaledBitmap(path) }.getOrNull() }?.let { setLargeIcon(it) }
        setContentTitle(title)
        setContentText(body)
    }

    private fun NotificationCompat.Builder.hideContent() {
        setContentTitle(context.getString(R.string.notification_private_title))
        setVisibility(NotificationCompat.VISIBILITY_SECRET)
    }

    /**
     * Shows a notification, in place of the one that [app] already shows under the same [tag]. One without a
     * tag never replaces another. [isSilentUpdate] replaces without sound or vibration. For a private app only
     * a neutral text is shown, and what the site sent goes to the history alone.
     */
    suspend fun dispatch(
        app: WebApp,
        title: String,
        body: String?,
        iconUrl: String?,
        tag: String?,
        isSilentUpdate: Boolean = false,
    ): DispatchResult = order.withLock { post(app, title, body, iconUrl, tag, isSilentUpdate) }

    /** Removes what app [appId] shows under [tag]. Quiet hours and permissions do not matter: this only takes away. */
    suspend fun close(appId: Long, tag: String) = order.withLock {
        notificationManagerProvider(context).cancel(notificationTag(appId, tag), NOTIFICATION_ID)
    }

    private suspend fun post(
        app: WebApp,
        title: String,
        body: String?,
        iconUrl: String?,
        tag: String?,
        isSilentUpdate: Boolean,
    ): DispatchResult {
        // Gate 0: global notifications disabled
        if (!isGlobalNotificationsEnabled()) {
            Log.d(TAG, "Dropped: global notifications disabled")
            return DispatchResult.Dropped.GloballyDisabled
        }

        // Gate 1: permission denied
        if (app.notificationPermission == NotificationPermission.DENIED) {
            Log.d(TAG, "Dropped: permission denied for app ${app.id}")
            return DispatchResult.Dropped.PermissionDenied
        }

        // Gate 2: permission not asked yet; suppress silently
        if (app.notificationPermission == NotificationPermission.NOT_ASKED) {
            Log.d(TAG, "Dropped: permission not asked for app ${app.id}")
            return DispatchResult.Dropped.NotAsked
        }

        // Gate 3: DND active
        if (isDndActive(app.dndStartHour, app.dndEndHour)) {
            Log.d(TAG, "Dropped: DND active for app ${app.id}")
            return DispatchResult.Dropped.DndActive
        }

        // Gate 4: rate limit
        val todayCount = countToday(app.id)
        if (todayCount >= RATE_LIMIT_PER_DAY) {
            Log.d(TAG, "Dropped: rate limit reached ($todayCount) for app ${app.id}")
            return DispatchResult.Dropped.RateLimited
        }

        // Gate 5: OS-level POST_NOTIFICATIONS permission
        if (!checkPostPermission(context)) {
            Log.d(TAG, "Dropped: OS POST_NOTIFICATIONS permission missing for app ${app.id}")
            return DispatchResult.Dropped.OsPermissionMissing
        }

        val category = app.categoryId?.let { getCategoryById?.invoke(it) }
        val groupId = if (category != null) "$GROUP_PREFIX${category.id}" else GROUP_ID_DEFAULT
        val groupName = if (category != null) category.name
            else context.getString(R.string.notification_channel_name_default)
        // Channel is per-app so each app appears as an individual item inside its category group.
        val channelId = NotificationChannelId.forApp(app.isolationId)
        val manager = notificationManagerProvider(context)

        // Create channel group (idempotent). Groups are the category headers; channels are apps.
        manager.createNotificationChannelGroup(
            android.app.NotificationChannelGroup(groupId, groupName)
        )

        // Create per-app channel inside the category group (idempotent: platform deduplicates).
        val channel = NotificationChannel(
            channelId,
            channelNameProvider(app.name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = channelDescProvider(app.name)
            group = groupId
        }
        manager.createNotificationChannel(channel)

        val safeTitle = title.take(MAX_TITLE_LEN)
        val safeBody = (body ?: "").take(MAX_BODY_LEN)

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIcon)
            .setColor(if (isNightMode) Color.WHITE else Color.BLACK)
            .apply { if (isPrivateNow(app)) hideContent() else showContent(safeTitle, safeBody, app.iconPath) }
            .setContentIntent(tapIntentProvider(app.id))
            .setAutoCancel(true)
            .setOnlyAlertOnce(isSilentUpdate)
            .build()

        val notificationTag = notificationTag(app.id, tag?.ifEmpty { null } ?: UUID.randomUUID().toString())
        @Suppress("MissingPermission") // POST_NOTIFICATIONS declared in app manifest; gated by checkPostPermission above
        manager.notify(notificationTag, NOTIFICATION_ID, notification)

        saveNotification(
            PwaNotification(
                appId = app.id,
                title = safeTitle,
                body = safeBody.ifEmpty { null },
                iconUrl = iconUrl?.take(MAX_ICON_LEN),
                timestamp = System.currentTimeMillis(),
                isRead = false,
            )
        )

        return DispatchResult.Posted(notificationTag)
    }
}
