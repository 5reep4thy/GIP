package com.gip.focus

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

class SessionStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("gip", Context.MODE_PRIVATE)

    fun now() = Now(
        elapsed = SystemClock.elapsedRealtime(),
        wall = System.currentTimeMillis(),
        bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
    )

    /** The running session, or null. Clears one that has run out. */
    fun load(): Session? {
        val duration = prefs.getLong("duration", 0)
        if (duration <= 0) return null
        val session = Session(
            mode = mode("mode"),
            apps = prefs.getStringSet("apps", emptySet()).orEmpty().toSet(),
            durationMs = duration,
            bootCount = prefs.getInt("boot", 0),
            endElapsed = prefs.getLong("endElapsed", 0),
            endWall = prefs.getLong("endWall", 0),
            exitReadyElapsed = prefs.getLong("exitReady", -1).takeIf { it >= 0 },
        )
        val now = now()
        if (session.remainingMs(now) <= 0) {
            clear()
            return null
        }
        val current = session.rebasedTo(now)
        if (current != session) save(current)
        return current
    }

    fun save(session: Session) {
        prefs.edit()
            .putString("mode", session.mode.name)
            .putStringSet("apps", session.apps)
            .putLong("duration", session.durationMs)
            .putInt("boot", session.bootCount)
            .putLong("endElapsed", session.endElapsed)
            .putLong("endWall", session.endWall)
            .putLong("exitReady", session.exitReadyElapsed ?: -1)
            .apply()
    }

    fun clear() {
        prefs.edit().remove("duration").apply()
    }

    private fun mode(key: String) =
        Mode.entries.find { it.name == prefs.getString(key, null) } ?: Mode.ALLOW_ONLY

    var lastMode: Mode
        get() = mode("lastMode")
        set(value) = prefs.edit().putString("lastMode", value.name).apply()

    /** Each mode remembers its own apps. */
    fun selection(mode: Mode): Set<String> =
        prefs.getStringSet(selectionKey(mode), emptySet()).orEmpty().toSet()

    fun saveSelection(mode: Mode, apps: Set<String>) =
        prefs.edit().putStringSet(selectionKey(mode), apps.toSet()).apply()

    private fun selectionKey(mode: Mode) = when (mode) {
        Mode.ALLOW_ONLY -> "selection"
        Mode.BLOCK -> "blockSelection"
    }

    var lastMinutes: Int
        get() = prefs.getInt("minutes", 30)
        set(value) = prefs.edit().putInt("minutes", value).apply()
}
