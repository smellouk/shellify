package io.shellify.app.core.engine

import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/**
 * Hands the notifications of all sites to [callback]. The delegate belongs to the runtime, so the one that
 * was set last gets everything.
 *
 * Gecko does not pass on the tag the site chose. It passes a hash of the origin, the session's context id
 * and that tag, or of a random id if the site gave none. So the tag is never empty, two notifications share
 * one only if the second replaces the first, and a close names exactly the notification it is meant for.
 */
class GeckoNotificationDelegate(private val callback: BrowserEngineCallback) : WebNotificationDelegate {

    override fun onShowNotification(notification: WebNotification) = dispatchNotification(notification, callback)

    // Only for a close() by the site: leaving or closing the page does not get here.
    override fun onCloseNotification(notification: WebNotification) = dispatchNotificationClosed(notification.tag, callback)
}
