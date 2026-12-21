package com.example.pillminder

import android.content.Context

/** Where the app is in the day's schedule. */
enum class Phase {
    WAIT_TAKE,  // "Tap the screen when you take pill N"
    COUNTDOWN,  // counting down to pill N
    ALARM,      // alarm ringing for pill N
    DONE        // "See you tomorrow" (resets after RESET_MINUTES)
}

/** A snapshot of the active reminder state, used for stepping back. */
data class RunState(val phase: Phase, val pill: Int, val endAt: Long)

/** Saves settings and the current state, so both survive the app or phone restarting. */
class Store(context: Context) {
    private val p = context.applicationContext
        .getSharedPreferences("pillminder", Context.MODE_PRIVATE)

    // ---- Settings ----

    var pillCount: Int
        get() = p.getInt("pillCount", 5)
        set(value) { p.edit().putInt("pillCount", value).apply() }

    /** Minutes between pill i and pill i+1 (entry 0 = pill 1 to pill 2). */
    var intervals: List<Int>
        get() = p.getString("intervals", null)
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?: emptyList()
        set(value) { p.edit().putString("intervals", value.joinToString(",")).apply() }

    /** Minutes to wait after taking [pill] (1-based) before the next one. */
    fun minutesAfter(pill: Int): Int = intervals.getOrNull(pill - 1) ?: DEFAULT_MINUTES

    /**
     * Chosen alarm sound:
     *  - null        -> phone's default alarm sound
     *  - SOUND_BEEP  -> built-in ToneGenerator beep burst
     *  - URI string  -> specific alarm ringtone URI
     */
    var alarmSound: String?
        get() = p.getString("alarmSound", null)
        set(value) {
            if (value == null) p.edit().remove("alarmSound").apply()
            else p.edit().putString("alarmSound", value).apply()
        }

    /** How long the alarm sound plays per burst, in milliseconds. */
    var playMs: Long
        get() = p.getLong("playMs", Beeper.DEFAULT_PLAY_MS)
        set(value) { p.edit().putLong("playMs", value).apply() }

    /** How often the alarm burst repeats, in milliseconds. */
    var repeatMs: Long
        get() = p.getLong("repeatMs", Beeper.DEFAULT_REPEAT_MS)
        set(value) { p.edit().putLong("repeatMs", value).apply() }

    // ---- Running state ----

    val running: Boolean get() = p.getBoolean("running", false)

    val phase: Phase
        get() = try {
            Phase.valueOf(p.getString("phase", null) ?: "")
        } catch (e: IllegalArgumentException) {
            Phase.WAIT_TAKE
        }

    /** The pill the current phase is about. */
    val pill: Int get() = p.getInt("pill", 1)

    /** When the countdown (or the "see you tomorrow" pause) ends, in epoch millis. */
    val endAt: Long get() = p.getLong("endAt", 0L)

    val canGoBack: Boolean get() = !p.getString("history", null).isNullOrEmpty()

    fun setState(phase: Phase, pill: Int, endAt: Long = 0L, recordHistory: Boolean = true) {
        val editor = p.edit()
        if (recordHistory && running) {
            val history = loadHistory().toMutableList()
            history += RunState(this.phase, this.pill, this.endAt)
            if (history.size > MAX_HISTORY) history.removeAt(0)
            editor.putString("history", serializeHistory(history))
        }
        editor
            .putBoolean("running", true)
            .putString("phase", phase.name)
            .putInt("pill", pill)
            .putLong("endAt", endAt)
            .commit()
    }

    fun peekPreviousState(): RunState? = loadHistory().lastOrNull()

    fun popPreviousState(): RunState? {
        val history = loadHistory().toMutableList()
        if (history.isEmpty()) return null
        val prev = history.removeAt(history.lastIndex)
        p.edit()
            .putString("history", serializeHistory(history))
            .putBoolean("running", true)
            .putString("phase", prev.phase.name)
            .putInt("pill", prev.pill)
            .putLong("endAt", prev.endAt)
            .commit()
        return prev
    }

    fun clearHistory() {
        p.edit().remove("history").commit()
    }

    fun stopRun() {
        p.edit()
            .putBoolean("running", false)
            .remove("history")
            .commit()
    }

    private fun loadHistory(): List<RunState> =
        p.getString("history", null)
            ?.split(";")
            ?.filter { it.isNotBlank() }
            ?.mapNotNull { entry ->
                val parts = entry.split(",")
                if (parts.size != 3) return@mapNotNull null
                val phase = try {
                    Phase.valueOf(parts[0])
                } catch (e: IllegalArgumentException) {
                    return@mapNotNull null
                }
                val pill = parts[1].toIntOrNull() ?: return@mapNotNull null
                val endAt = parts[2].toLongOrNull() ?: return@mapNotNull null
                RunState(phase, pill, endAt)
            }
            ?: emptyList()

    private fun serializeHistory(history: List<RunState>): String =
        history.joinToString(";") { "${it.phase.name},${it.pill},${it.endAt}" }

    companion object {
        const val DEFAULT_MINUTES = 270   // 4 h 30 min
        const val RESET_MINUTES = 120      // "See you tomorrow" shows this long, then restarts
        const val SOUND_BEEP = "beep"     // built-in ToneGenerator beep burst option
        private const val MAX_HISTORY = 20
    }
}
