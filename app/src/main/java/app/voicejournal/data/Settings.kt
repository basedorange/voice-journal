package app.voicejournal.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeChoice(val label: String) {
    TEAL_CORAL("Teal & coral"),
    CORAL_TEAL("Coral & teal"),
    SAGE_SAND("Sage & sand"),
    DUSK_ROSE("Dusk & rose"),
    WALLPAPER("Match my wallpaper"),
}

enum class DarkMode(val label: String) { SYSTEM("Follow phone"), LIGHT("Light"), DARK("Dark") }

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _name = MutableStateFlow(prefs.getString("name", "") ?: "")
    val name: StateFlow<String> = _name

    private val _theme = MutableStateFlow(
        runCatching { ThemeChoice.valueOf(prefs.getString("theme", "")!!) }.getOrDefault(ThemeChoice.TEAL_CORAL)
    )
    val theme: StateFlow<ThemeChoice> = _theme

    private val _darkMode = MutableStateFlow(
        runCatching { DarkMode.valueOf(prefs.getString("darkMode", "")!!) }.getOrDefault(DarkMode.SYSTEM)
    )
    val darkMode: StateFlow<DarkMode> = _darkMode

    fun setName(value: String) {
        prefs.edit().putString("name", value.trim()).apply()
        _name.value = value.trim()
    }

    fun setTheme(value: ThemeChoice) {
        prefs.edit().putString("theme", value.name).apply()
        _theme.value = value
    }

    fun setDarkMode(value: DarkMode) {
        prefs.edit().putString("darkMode", value.name).apply()
        _darkMode.value = value
    }

    private val _reminderOn = MutableStateFlow(prefs.getBoolean("reminderOn", false))
    val reminderOn: StateFlow<Boolean> = _reminderOn

    /** Minutes after midnight, local time. Default 8:00 PM. */
    private val _reminderMinutes = MutableStateFlow(prefs.getInt("reminderMinutes", 20 * 60))
    val reminderMinutes: StateFlow<Int> = _reminderMinutes

    private val _lockOn = MutableStateFlow(prefs.getBoolean("lockOn", false))
    val lockOn: StateFlow<Boolean> = _lockOn

    fun setReminder(on: Boolean, minutes: Int = _reminderMinutes.value) {
        prefs.edit().putBoolean("reminderOn", on).putInt("reminderMinutes", minutes).apply()
        _reminderOn.value = on
        _reminderMinutes.value = minutes
    }

    fun setLock(on: Boolean) {
        prefs.edit().putBoolean("lockOn", on).apply()
        _lockOn.value = on
    }

    private val suggested = context.getSharedPreferences("tag-suggestions", Context.MODE_PRIVATE)

    /**
     * True the first time it's called for an entry. Tags are suggested on their
     * own once per entry, not on every open, since each run wakes the on-device model.
     */
    fun claimTagSuggestion(entryId: Long): Boolean {
        val key = entryId.toString()
        if (suggested.getBoolean(key, false)) return false
        suggested.edit().putBoolean(key, true).apply()
        return true
    }

    fun defaultTitle(number: Int): String {
        val n = name.value
        return if (n.isBlank()) "Journal Entry #$number" else "$n Journal Entry #$number"
    }

    // Update notifications: on by default.

    private val _updateNotifyOn = MutableStateFlow(prefs.getBoolean("updateNotifyOn", true))
    val updateNotifyOn: StateFlow<Boolean> = _updateNotifyOn

    fun setUpdateNotify(on: Boolean) {
        prefs.edit().putBoolean("updateNotifyOn", on).apply()
        _updateNotifyOn.value = on
    }

    /** Newest build already announced, so each build notifies once. */
    var notifiedBuild: Int
        get() = prefs.getInt("notifiedBuild", 0)
        set(v) { prefs.edit().putInt("notifiedBuild", v).apply() }

    /** When the app last checked for an update (ms), to space out checks on open. */
    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0L)
        set(v) { prefs.edit().putLong("lastUpdateCheck", v).apply() }

    // Weekly review: a Sunday notification summing up the week. On by default.

    private val _weeklyReviewOn = MutableStateFlow(prefs.getBoolean("weeklyReviewOn", true))
    val weeklyReviewOn: StateFlow<Boolean> = _weeklyReviewOn
    /** Minutes after midnight on Sunday. Default 7:00 PM. */
    private val _weeklyReviewMinutes = MutableStateFlow(prefs.getInt("weeklyReviewMinutes", 19 * 60))
    val weeklyReviewMinutes: StateFlow<Int> = _weeklyReviewMinutes

    fun setWeeklyReview(on: Boolean, minutes: Int = _weeklyReviewMinutes.value) {
        prefs.edit().putBoolean("weeklyReviewOn", on).putInt("weeklyReviewMinutes", minutes).apply()
        _weeklyReviewOn.value = on
        _weeklyReviewMinutes.value = minutes
    }

    // Random check-ins

    private val _checkInsOn = MutableStateFlow(prefs.getBoolean("checkInsOn", false))
    val checkInsOn: StateFlow<Boolean> = _checkInsOn
    private val _checkInCount = MutableStateFlow(prefs.getInt("checkInCount", 5))
    val checkInCount: StateFlow<Int> = _checkInCount
    /** Window in minutes after midnight. Default 9:00 AM to 9:00 PM. */
    private val _checkInStart = MutableStateFlow(prefs.getInt("checkInStart", 9 * 60))
    val checkInStart: StateFlow<Int> = _checkInStart
    private val _checkInEnd = MutableStateFlow(prefs.getInt("checkInEnd", 21 * 60))
    val checkInEnd: StateFlow<Int> = _checkInEnd
    /** Minimum minutes between two prompts. */
    /** Feelings menu starts on the right and opens leftward (right thumb). Off: mirrored for the left thumb. */
    private val _rightHanded = MutableStateFlow(prefs.getBoolean("rightHanded", true))
    val rightHanded: StateFlow<Boolean> = _rightHanded
    fun setRightHanded(v: Boolean) {
        prefs.edit().putBoolean("rightHanded", v).apply()
        _rightHanded.value = v
    }

    private val _checkInGap = MutableStateFlow(prefs.getInt("checkInGap", 75))
    val checkInGap: StateFlow<Int> = _checkInGap
    /** Epoch day paused ("not today"), or -1. */
    private val _checkInPausedDay = MutableStateFlow(prefs.getLong("checkInPausedDay", -1L))
    val checkInPausedDay: StateFlow<Long> = _checkInPausedDay

    fun setCheckIns(
        on: Boolean = _checkInsOn.value,
        count: Int = _checkInCount.value,
        start: Int = _checkInStart.value,
        end: Int = _checkInEnd.value,
        gap: Int = _checkInGap.value,
    ) {
        prefs.edit().putBoolean("checkInsOn", on).putInt("checkInCount", count).putInt("checkInStart", start)
            .putInt("checkInEnd", end).putInt("checkInGap", gap).apply()
        _checkInsOn.value = on; _checkInCount.value = count; _checkInStart.value = start
        _checkInEnd.value = end; _checkInGap.value = gap
    }

    fun setCheckInPausedDay(day: Long) {
        prefs.edit().putLong("checkInPausedDay", day).apply()
        _checkInPausedDay.value = day
    }

    /** Last epoch day whose random prompts have been planned. */
    var checkInPlannedThrough: Long
        get() = prefs.getLong("checkInPlannedThrough", -1L)
        set(v) { prefs.edit().putLong("checkInPlannedThrough", v).apply() }
}
