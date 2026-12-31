import android.app.Notification
import android.app.Person
import android.os.Bundle
import com.local.unifiedinbox.collector.NotificationParser
import com.local.unifiedinbox.model.*
import com.local.unifiedinbox.rules.*
import org.junit.Test

private fun originalTests(): Int {
    var completed = 0
    for (group in listOf(RuleEngineTest(), MessageKeysTest())) {
        for (method in group.javaClass.declaredMethods) {
            if (method.isAnnotationPresent(Test::class.java)) {
                method.invoke(group)
                completed++
            }
        }
    }
    return completed
}

private fun parse(source: MessageSource, extra: Bundle, now: Long = 10L) =
    NotificationParser.parse(Notification(extra), source, now)

private fun IncomingMessage.key() =
    MessageKeys.clientId(source.apiValue, conversation, sender, content, messageTimeMillis)

fun main() {
    val original = originalTests()
    check(original == 15)
    val wx = MessageSource.WECHAT
    val qq = MessageSource.QQ
    val scenarios = mutableListOf<String>()
    fun verify(code: String, ok: Boolean) {
        check(ok) { code }
        scenarios += code
    }
    verify("source", MessageSource.fromPackage("com.tencent.mobileqq") == qq &&
        MessageSource.fromPackage("com.tencent.mm") == wx &&
        MessageSource.fromPackage("synthetic.other") == null)
    val privateText = Bundle("android.title" to "合成甲", "android.text" to "08:30上课")
    val single = parse(wx, privateText).single()
    verify("privateTime", single.content == "08:30上课" && single.sender.isEmpty())
    verify("fallbackTime", parse(wx, privateText, 11L).single().key() != single.key())
    verify("crossPlatform", parse(qq, privateText).single().key() != single.key())
    val merged = Bundle(
        "android.conversationTitle" to "合成小组", "android.title" to "消息",
        "android.messages" to arrayOf(
            Bundle("sender_person" to Person("甲"), "text" to "实验一", "time" to 40L),
            Bundle("sender" to "乙", "text" to "实验二", "time" to 60L)))
    val rows = parse(qq, merged)
    verify("structured", rows.map { it.sender } == listOf("甲", "乙") &&
        rows.all { it.conversation == "合成小组" })
    verify("replay", parse(qq, merged, 35L).map { it.key() } == rows.map { it.key() })
    verify("appTitle", parse(wx, Bundle("android.title" to "微信", "android.text" to "收到新消息")).isEmpty())
    verify("senderFallback", parse(qq, Bundle("android.title" to "QQ",
        "android.sender" to "合成甲", "android.text" to "摘要")).single().conversation == "合成甲")
    verify("noBody", parse(qq, Bundle("android.title" to "合成甲")).isEmpty())
    val summary = parse(wx, Bundle("android.title" to "合成小组", "android.text" to "收到3条新消息"))
    verify("summaryAsBody", summary.single().content == "收到3条新消息")
    val sameName = listOf(Rule("g", RuleType.GROUP, "合成甲", true),
        Rule("c", RuleType.CONTACT, "合成甲", true))
    verify("roleAmbiguous", RuleEngine.evaluate(single.conversation, single.content, sameName).size == 2)
    val flat = parse(qq, Bundle("android.title" to "合成甲", "android.textLines" to arrayOf("第一条", "第二条")))
    verify("flatLines", flat.single().content == "第一条\n第二条")
    println("REPLAY_OK upstream=$original synthetic=${scenarios.size} android=false realAccess=false")
    println(scenarios.joinToString(","))
    com.local.unifiedinbox.collector.lifecycle()
}
