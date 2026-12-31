package android.service.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context

class StatusBarNotification(val packageName: String, val notification: Notification?, val postTime: Long)

open class NotificationListenerService : Context() {
    open fun onCreate() {}
    open fun onListenerConnected() {}
    open fun onListenerDisconnected() {}
    open fun onDestroy() {}
    open fun onNotificationPosted(sbn: StatusBarNotification?) {}

    companion object {
        var rebinds = 0
        var reject = false
        fun requestRebind(target: ComponentName) {
            rebinds++
            if (reject) throw IllegalStateException("simulated rejection")
        }
    }
}
