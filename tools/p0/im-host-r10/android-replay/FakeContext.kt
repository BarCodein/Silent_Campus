package android.content

open class Context { val packageName = "sample.reader" }
class ComponentName(val context: Context, val target: Class<*>)
class Intent(val action: String) {
    companion object { const val ACTION_BOOT_COMPLETED = "test.boot" }
}
abstract class BroadcastReceiver { abstract fun onReceive(context: Context, intent: Intent) }
