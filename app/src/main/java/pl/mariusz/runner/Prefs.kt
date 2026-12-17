package pl.mariusz.runner

import android.content.Context
import androidx.core.content.edit

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("runner", Context.MODE_PRIVATE)

    var minutes: Int
        get() = p.getInt("minutes", 30)
        set(v) = p.edit { putInt("minutes", v) }
    var remind: Boolean
        get() = p.getBoolean("remind", true)
        set(v) = p.edit { putBoolean("remind", v) }
    var remindHour: Int
        get() = p.getInt("remindHour", 19)
        set(v) = p.edit { putInt("remindHour", v) }
    var remindMinute: Int
        get() = p.getInt("remindMinute", 0)
        set(v) = p.edit { putInt("remindMinute", v) }
    var setupSeen: Boolean
        get() = p.getBoolean("setupSeen", false)
        set(v) = p.edit { putBoolean("setupSeen", v) }
}
