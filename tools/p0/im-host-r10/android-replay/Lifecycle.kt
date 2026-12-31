package com.local.unifiedinbox.collector

import android.app.Notification
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.local.unifiedinbox.*
import com.local.unifiedinbox.boot.BootReceiver
import com.local.unifiedinbox.model.*
import com.local.unifiedinbox.upload.UploadScheduler

object CollectorState {
    var active = false
    fun setConnected(value: Boolean) { active = value }
}

fun lifecycle() {
    val service = InboxNotificationListenerService()
    val boot = BootReceiver()
    val posted = Notification(Bundle("android.title" to "合成会话", "android.text" to "实验安排"))
    val wx = MessageSource.WECHAT.packageName
    val qq = MessageSource.QQ.packageName
    fun post(pkg: String, id: Long, notice: Notification = posted) {
        service.onNotificationPosted(StatusBarNotification(pkg, notice, id))
    }
    boot.onReceive(service, Intent("other"))
    check(UploadScheduler.requested == 0 && NotificationListenerService.rebinds == 0)
    boot.onReceive(service, Intent(Intent.ACTION_BOOT_COMPLETED))
    check(UploadScheduler.requested == 1 && NotificationListenerService.rebinds == 1)
    NotificationListenerService.reject = true
    boot.onReceive(service, Intent(Intent.ACTION_BOOT_COMPLETED))
    check(!CollectorState.active && NotificationListenerService.rebinds == 2)
    service.onCreate()
    service.onListenerConnected()
    check(CollectorState.active && Recorder.batches.isEmpty())
    post(service.packageName, 1)
    post("synthetic.unrelated", 2)
    check(Counters.counts.isEmpty())
    post(qq, 3, Notification(posted.extras, flags = Notification.FLAG_GROUP_SUMMARY))
    check(Counters.counts[MetricType.SUMMARY_SKIPPED] == 1L && Recorder.batches.isEmpty())
    post(wx, 4)
    check(Counters.counts[MetricType.SKIPPED_NO_RULE] == 1L && Recorder.batches.isEmpty())
    LocalRules.values = listOf(Rule("local", RuleType.GROUP, "合成会话", true))
    post(wx, 5)
    check(!Recorder.batches.single().first && RequestLog.count == 0)
    Settings.isConfigured = true
    post(qq, 6)
    check(Recorder.batches.last().second.single().source == MessageSource.QQ)
    check(Recorder.batches.last().first && RequestLog.count == 1 && UploadScheduler.requested == 3)
    Recorder.fail = true
    post(qq, 7)
    check(RequestLog.count == 1 && Recorder.batches.size == 2)
    Recorder.fail = false
    service.onListenerDisconnected()
    check(!CollectorState.active)
    // Force an artificial late call; whether Android delivers one is outside this experiment.
    post(wx, 8)
    check(Recorder.batches.size == 3 && RequestLog.count == 2)
    service.onDestroy()
    val next = InboxNotificationListenerService()
    next.onCreate()
    next.onListenerConnected()
    check(CollectorState.active && Recorder.batches.size == 3 && RequestLog.count == 2)
    next.onDestroy()
    check(!CollectorState.active)
    println("LIFECYCLE_OK bootRequests=2 lateCallbackAccepted=1 reconnectReplay=0 services=false sends=0")
}
