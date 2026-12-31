package android.app

import android.os.Bundle

data class Person(val name: String)

class Notification(val extras: Bundle?, val `when`: Long = 0L, val flags: Int = 0) {
    companion object {
        const val FLAG_GROUP_SUMMARY = 512
        const val EXTRA_TITLE = "android.title"
        const val EXTRA_CONVERSATION_TITLE = "android.conversationTitle"
        const val EXTRA_MESSAGES = "android.messages"
        const val EXTRA_BIG_TEXT = "android.bigText"
        const val EXTRA_TEXT = "android.text"
        const val EXTRA_TEXT_LINES = "android.textLines"
        const val EXTRA_SUB_TEXT = "android.subText"
        const val EXTRA_SUMMARY_TEXT = "android.summaryText"
    }
}
