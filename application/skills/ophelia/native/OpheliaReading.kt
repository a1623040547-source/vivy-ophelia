package app.vivy.android

import android.content.Context

/** An opaque reading anchor, separate from messages and notes. */
internal class OpheliaReading(context: Context, room: String, project: String) {
    private val prefs = context.getSharedPreferences("ophelia_reading", Context.MODE_PRIVATE)
    private val key = "$room/${SessionLog.id(project)}"
    val uid get() = prefs.getString(key, null)
    val offset get() = prefs.getInt("$key/offset", 0).coerceAtLeast(0)
    fun save(uid: String, offset: Int) {
        prefs.edit().putString(key, uid).putInt("$key/offset", offset).apply()
    }
    fun clear() {
        prefs.edit().remove(key).remove("$key/offset").apply()
    }
}
