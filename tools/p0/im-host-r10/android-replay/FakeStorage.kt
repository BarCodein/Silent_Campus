package com.local.unifiedinbox

import com.local.unifiedinbox.model.*

// In-memory ports to observe requests, not actual Android persistence, OS grants or deliveries.
object AppGraph {
    fun initialize(context: Any) {}
    val appScope = Unit
    val metricsStore = Counters
    val repository = Recorder
    val configStore = Settings
    val ruleStore = LocalRules
    val heartbeatManager = Heartbeat
    val uploadCoordinator = RequestLog
}
object Heartbeat {
    fun onListenerConnected() {}
    fun onListenerDisconnected() {}
}
object Settings {
    var isConfigured = false
    fun snapshot() = this
}
object LocalRules {
    var values = emptyList<Rule>()
    fun all() = values
}
object RequestLog {
    var count = 0
    fun requestUpload() { count++ }
}
object Counters {
    val counts = mutableMapOf<MetricType, Long>()
    fun increment(type: MetricType, atMillis: Long, amount: Long = 1L) {
        counts[type] = counts.getOrDefault(type, 0L) + amount
    }
    fun setLastNotificationAt(atMillis: Long) {}
}
object Recorder {
    val batches = mutableListOf<Pair<Boolean, List<OutboxMessage>>>()
    var fail = false
    fun prune(now: Long) {}
    fun enqueueMatched(messages: List<OutboxMessage>, now: Long, queueForUpload: Boolean): EnqueueResult {
        if (fail) throw IllegalStateException("simulated storage failure")
        batches += queueForUpload to messages
        return EnqueueResult(messages.size, 0)
    }
}
