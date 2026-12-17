package pl.mariusz.runner

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import pl.mariusz.runner.core.Fix
import pl.mariusz.runner.core.Format
import pl.mariusz.runner.core.Phase
import pl.mariusz.runner.core.Signal
import pl.mariusz.runner.core.Status
import pl.mariusz.runner.core.Workout
import pl.mariusz.runner.core.WorkoutEngine

/** Stan trwającego treningu dla ekranu. */
data class Live(
    val phase: Phase,
    val targetMin: Int,
    val remainingMs: Long,
    val distanceM: Double,
    val currentPace: Double?,
    val averagePace: Double?,
    val gpsWeak: Boolean,
    /** Null, gdy telefon nie liczy kroków. */
    val cadence: Int?,
)

object WorkoutHub {
    val live = MutableStateFlow<Live?>(null)

    /** Trening, którego podsumowanie czeka na pokazanie. */
    val finishedId = MutableStateFlow<Long?>(null)

    fun start(context: Context, minutes: Int) {
        context.startForegroundService(
            intent(context, WorkoutService.START).putExtra(WorkoutService.MINUTES, minutes),
        )
    }

    fun send(context: Context, action: String) {
        if (live.value != null) context.startService(intent(context, action))
    }

    fun intent(context: Context, action: String): Intent =
        Intent(context, WorkoutService::class.java).setAction(action)
}

class WorkoutService : Service(), LocationListener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var signals: Signals
    private lateinit var locations: LocationManager
    private lateinit var sensors: SensorManager
    private lateinit var wakeLock: PowerManager.WakeLock
    private var engine: WorkoutEngine? = null
    private var countsSteps = false
    private var targetMin = 0
    private var startedAt = 0L
    private var lastSave = 0L
    private var lastNotify = 0L
    private var notifiedPhase: Phase? = null
    private var points = mutableListOf<TrackPoint>()

    /** Dostępne tylko w wątku bazy. */
    private var rowId = 0L

    private val ticker = object : Runnable {
        override fun run() {
            val e = engine ?: return
            e.advance(now())
            publish()
            if (engine != null) handler.postDelayed(this, 1000 - SystemClock.uptimeMillis() % 1000)
        }
    }
    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val e = engine ?: return
            val now = now()
            // Część telefonów podaje czas z innego zegara, wtedy liczy się chwila odbioru.
            val time = (event.timestamp / 1_000_000).takeIf { it in now - 10_000..now } ?: now
            val before = e.phase
            e.onStep(time, now)
            if (e.phase != before) publish()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    private val shutdown = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        signals = Signals(this)
        locations = getSystemService(LocationManager::class.java)
        sensors = getSystemService(SensorManager::class.java)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "runner:workout")
        wakeLock.setReferenceCounted(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val e = engine
        when (intent?.action) {
            START -> if (e == null) begin(intent?.getIntExtra(MINUTES, 30) ?: 30)
            SKIP -> e?.skipGps(now())
            PAUSE -> e?.pause(now())
            RESUME -> e?.resume(now())
            FINISH -> if (e?.phase == Phase.WAITING_GPS) cancelWaiting() else e?.finishEarly(now())
        }
        if (engine != null) publish() else if (intent?.action != FINISH) stopSelf()
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // ekran startowy sprawdza zgodę przed uruchomieniem usługi
    private fun begin(minutes: Int) {
        handler.removeCallbacks(shutdown)
        targetMin = minutes
        startedAt = 0
        lastSave = 0
        points = mutableListOf()
        engine = WorkoutEngine(minutes * 60_000L, app.prefs.autoPause, signals::play)
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        wakeLock.acquire(MAX_WAKE_MS)
        locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        val sensor = Steps.sensor(this)
        countsSteps = sensor != null && Steps.allowed(this) &&
            sensors.registerListener(stepListener, sensor, SensorManager.SENSOR_DELAY_NORMAL, 0, handler)
        handler.post(ticker)
    }

    override fun onLocationChanged(location: Location) {
        val e = engine ?: return
        val fix = Fix(
            timeMs = location.elapsedRealtimeNanos / 1_000_000,
            lat = location.latitude,
            lon = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
            speedMps = if (location.hasSpeed()) location.speed else null,
        )
        e.onFix(fix, now())
        val paused = e.phase == Phase.PAUSED || e.phase == Phase.AUTO_PAUSED
        if ((paused || e.phase == Phase.RUNNING) && fix.accuracyM <= WorkoutEngine.MAX_ACCURACY_M) {
            points += TrackPoint(
                System.currentTimeMillis(), fix.lat, fix.lon, fix.accuracyM, fix.speedMps, cadence(e), paused,
            )
        }
        publish()
    }

    // Android 10 nie ma domyślnych wersji tych metod, bez nich aplikacja by się wywróciła.
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    private fun publish() {
        val e = engine ?: return
        if (startedAt == 0L && e.phase != Phase.WAITING_GPS) {
            startedAt = System.currentTimeMillis()
            lastSave = now()
            val row = row(e, Status.ACTIVE)
            app.scope.launch { rowId = app.store.insert(row) }
        }
        if (e.phase == Phase.FINISHED) {
            complete(e)
            return
        }
        if (startedAt != 0L && now() - lastSave >= SAVE_EVERY_MS) {
            lastSave = now()
            persist(row(e, Status.ACTIVE))
        }
        WorkoutHub.live.value = Live(
            e.phase, targetMin, e.remainingMs, e.distanceM, e.currentPace, e.averagePace, e.gpsWeak,
            cadence(e),
        )
        if (e.phase != notifiedPhase || now() - lastNotify >= NOTIFY_EVERY_MS) {
            notifiedPhase = e.phase
            lastNotify = now()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
        }
    }

    private fun complete(e: WorkoutEngine) {
        val row = row(e, if (e.completed) Status.COMPLETED else Status.INTERRUPTED)
        val batch = points
        points = mutableListOf()
        stopMeasuring()
        app.scope.launch {
            app.store.save(row.copy(id = rowId), batch)
            Reminders.schedule(app)
            WorkoutHub.finishedId.value = rowId
            WorkoutHub.live.value = null
        }
        // Usługa zostaje jeszcze chwilę, żeby gong wybrzmiał przy zgaszonym ekranie.
        handler.postDelayed(shutdown, 5000)
    }

    private fun cancelWaiting() {
        stopMeasuring()
        WorkoutHub.live.value = null
        stopSelf()
    }

    private fun stopMeasuring() {
        engine = null
        notifiedPhase = null
        handler.removeCallbacks(ticker)
        locations.removeUpdates(this)
        sensors.unregisterListener(stepListener)
    }

    private fun cadence(e: WorkoutEngine) = if (countsSteps) e.cadence else null

    private fun persist(row: Workout) {
        val batch = points
        points = mutableListOf()
        app.scope.launch { app.store.save(row.copy(id = rowId), batch) }
    }

    private fun row(e: WorkoutEngine, status: Status) =
        Workout(0, startedAt, targetMin, e.activeMs, e.distanceM, status, e.gpsWeak)

    private fun notification(): Notification {
        val e = engine
        val phase = e?.phase ?: Phase.WAITING_GPS
        val title = when (phase) {
            Phase.WAITING_GPS -> "Szukam GPS"
            Phase.RUNNING -> "Biegniesz"
            Phase.AUTO_PAUSED -> "Pauza automatyczna"
            Phase.PAUSED -> "Pauza"
            Phase.FINISHED -> "Koniec treningu"
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, RunnerApp.CH_WORKOUT)
            .setSmallIcon(R.drawable.ic_run)
            .setContentTitle(title)
            .setContentText("Zostało ${Format.clock(e?.remainingMs ?: 0)}, ${Format.km(e?.distanceM ?: 0.0)} km")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when (phase) {
            Phase.RUNNING -> builder.addAction(0, "Pauza", command(PAUSE, 1))
            Phase.PAUSED, Phase.AUTO_PAUSED -> builder.addAction(0, "Wznów", command(RESUME, 2))
            else -> Unit
        }
        return builder.build()
    }

    private fun command(action: String, code: Int) = PendingIntent.getService(
        this, code, WorkoutHub.intent(this, action), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun now() = SystemClock.elapsedRealtime()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        locations.removeUpdates(this)
        sensors.unregisterListener(stepListener)
        if (wakeLock.isHeld) wakeLock.release()
        if (engine != null) WorkoutHub.live.value = null
        super.onDestroy()
    }

    companion object {
        const val START = "start"
        const val SKIP = "skip"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val FINISH = "finish"
        const val MINUTES = "minutes"
        private const val NOTIFICATION = 1
        private const val SAVE_EVERY_MS = 15_000L
        private const val NOTIFY_EVERY_MS = 5_000L
        private const val MAX_WAKE_MS = 12 * 60 * 60_000L
    }
}
