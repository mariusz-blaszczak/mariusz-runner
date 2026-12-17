package pl.mariusz.runner

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class RunnerApp : Application() {
    /** Jeden wątek bazy: zapisy z treningu zachowują kolejność. */
    val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + io)
    lateinit var store: WorkoutStore
        private set
    lateinit var prefs: Prefs
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        store = WorkoutStore(this)
        val workout = NotificationChannel(CH_WORKOUT, "Trening", NotificationManager.IMPORTANCE_DEFAULT)
        workout.setSound(null, null)
        workout.enableVibration(false)
        val reminder = NotificationChannel(CH_REMINDER, "Przypomnienia", NotificationManager.IMPORTANCE_DEFAULT)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannels(listOf(workout, reminder))
        scope.launch {
            // Nowy proces oznacza, że żaden trening nie trwa: domykamy ubite przez system.
            store.closeOrphans()
            Reminders.schedule(this@RunnerApp)
        }
    }

    companion object {
        const val CH_WORKOUT = "workout"
        const val CH_REMINDER = "reminder"
    }
}

val Context.app get() = applicationContext as RunnerApp
