package app.vivy.android

/** Establish the boundary once, before admitting new background work. */
internal fun orderWindow(host: Main, roomId: String): Int {
    val prefs = host.getSharedPreferences("ophelia-notices", 0)
    val count = prefs.getInt(roomId, -1)
    if (count >= 0) return count
    val state = OpheliaThread.open(host.noBackupFilesDir)
    check(state.room == roomId)
    val boundary = state.ids.size - if (state.pending.isBlank()) 0 else 1
    check(prefs.edit().putInt(roomId, boundary).commit())
    return boundary
}
