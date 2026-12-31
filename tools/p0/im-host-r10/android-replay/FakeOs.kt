package android.os

// Synthetic data only. Deliberately exposes no Android system services.
object Build {
    object VERSION { const val SDK_INT = 35 }
    object VERSION_CODES { const val P = 28 }
}

class Bundle(vararg elements: Pair<String, Any>) {
    private val values = elements.toMap()
    fun getCharSequence(key: String) = values[key] as? CharSequence
    fun getLong(key: String, fallback: Long) = (values[key] as? Long) ?: fallback
    fun getParcelableArray(key: String) = values[key] as? Array<*>
    fun get(key: String) = values[key]
    fun getCharSequenceArray(key: String) = (values[key] as? Array<*>)
        ?.filterIsInstance<CharSequence>()?.toTypedArray()
}
