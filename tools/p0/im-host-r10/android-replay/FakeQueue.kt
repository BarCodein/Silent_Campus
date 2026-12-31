package com.local.unifiedinbox.upload

object UploadScheduler {
    var requested = 0
    fun enqueueRetry(context: Any) { requested++ }
}
