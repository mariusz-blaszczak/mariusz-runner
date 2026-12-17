package pl.mariusz.runner

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.launch
import pl.mariusz.runner.core.ReminderPlan
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object Reminders {
    const val ACTION = "pl.mariusz.runner.REMIND"
    private const val NOTIFICATION = 2

    /** Ustawia następny alarm. Wołaj z [RunnerApp.io]. */
    fun schedule(context: Context) {
        val app = context.app
        val intent = PendingIntent.getBroadcast(
            app, 0, Intent(app, ReminderReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val alarms = app.getSystemService(AlarmManager::class.java)
        alarms.cancel(intent)
        if (!app.prefs.remind) return
        val at = LocalTime.of(app.prefs.remindHour, app.prefs.remindMinute)
        val next = ReminderPlan.next(lastWorkout(app), LocalDateTime.now(), at) ?: return
        val millis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
    }

    fun show(context: Context) {
        val app = context.app
        val last = lastWorkout(app) ?: return
        val days = ChronoUnit.DAYS.between(last, LocalDate.now())
        if (!app.prefs.remind || days < 1 || WorkoutHub.live.value != null) return
        val open = PendingIntent.getActivity(
            app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(app, RunnerApp.CH_REMINDER)
            .setSmallIcon(R.drawable.ic_run)
            .setContentTitle("Jutro trening, zaplanuj")
            .setContentText(if (days == 1L) "Ostatni bieg był wczoraj." else "Ostatni bieg był $days dni temu.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        app.getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification)
    }

    private fun lastWorkout(app: RunnerApp): LocalDate? = app.store.all().firstOrNull()?.let {
        Instant.ofEpochMilli(it.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        context.app.scope.launch {
            try {
                if (intent.action == Reminders.ACTION) Reminders.show(context)
                Reminders.schedule(context)
            } finally {
                result.finish()
            }
        }
    }
}
