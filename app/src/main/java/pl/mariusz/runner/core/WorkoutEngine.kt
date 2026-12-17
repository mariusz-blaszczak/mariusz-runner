package pl.mariusz.runner.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Pomiar GPS. [timeMs] pochodzi z zegara monotonicznego, tak samo jak `now` w silniku. */
data class Fix(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float? = null,
)

enum class Phase { WAITING_GPS, RUNNING, AUTO_PAUSED, PAUSED, FINISHED }

enum class Signal { PAUSE, RESUME, END }

/** Logika treningu bez zależności od Androida. Wszystkie wywołania z jednego wątku. */
class WorkoutEngine(
    val targetMs: Long,
    private val onSignal: (Signal) -> Unit = {},
) {
    var phase = Phase.WAITING_GPS
        private set
    var activeMs = 0L
        private set
    var distanceM = 0.0
        private set
    var gpsWeak = false
        private set

    /** Prawda tylko wtedy, gdy upłynął cały zaplanowany czas. */
    var completed = false
        private set

    private var lastNow = 0L
    private var pausedSince = 0L
    private var lastGoodAt = 0L
    private var stillSince: Long? = null
    private var movingFixes = 0
    private var outliers = 0
    private var anchor: Fix? = null
    private var lastGood: Fix? = null
    private val samples = ArrayDeque<Pair<Long, Double>>()

    val remainingMs get() = targetMs - activeMs

    /** Średnie tempo w sekundach na kilometr. */
    val averagePace: Double? get() = pace(activeMs, distanceM)

    /** Tempo z ostatnich ok. 30 sekund. */
    val currentPace: Double?
        get() {
            if (phase != Phase.RUNNING) return null
            val first = samples.firstOrNull() ?: return null
            val last = samples.last()
            return pace(last.first - first.first, last.second - first.second)
        }

    fun skipGps(now: Long) {
        if (phase != Phase.WAITING_GPS) return
        gpsWeak = true
        run(now, null)
    }

    fun pause(now: Long) {
        advance(now)
        when (phase) {
            Phase.RUNNING -> enterPause(Phase.PAUSED, now)
            Phase.AUTO_PAUSED -> phase = Phase.PAUSED
            else -> Unit
        }
    }

    fun resume(now: Long) {
        advance(now)
        if (phase == Phase.PAUSED || phase == Phase.AUTO_PAUSED) run(now, null)
    }

    fun finishEarly(now: Long) {
        advance(now)
        if (phase != Phase.FINISHED) finish(false)
    }

    fun advance(now: Long) {
        val dt = (now - lastNow).coerceAtLeast(0)
        lastNow = maxOf(now, lastNow)
        when (phase) {
            Phase.RUNNING -> {
                activeMs += dt
                if (activeMs >= targetMs) {
                    activeMs = targetMs
                    finish(true)
                    return
                }
                if (now - lastGoodAt > GPS_LOST_MS) gpsWeak = true
                samples.addLast(activeMs to distanceM)
                while (activeMs - samples.first().first > PACE_WINDOW_MS) samples.removeFirst()
            }
            Phase.PAUSED, Phase.AUTO_PAUSED -> if (now - pausedSince >= MAX_PAUSE_MS) finish(false)
            else -> Unit
        }
    }

    fun onFix(fix: Fix, now: Long) {
        advance(now)
        if (fix.accuracyM > MAX_ACCURACY_M) return
        val speed = fix.speedMps?.toDouble() ?: lastGood?.let {
            val dt = fix.timeMs - it.timeMs
            if (dt > 0) distance(it, fix) * 1000 / dt else null
        }
        when (phase) {
            Phase.WAITING_GPS -> if (fix.accuracyM <= START_ACCURACY_M) run(now, fix)
            Phase.RUNNING -> {
                lastGoodAt = now
                measure(fix)
                if (speed != null && speed < STILL_MPS) {
                    val since = stillSince ?: fix.timeMs.also { stillSince = it }
                    if (fix.timeMs - since >= AUTO_PAUSE_MS) enterPause(Phase.AUTO_PAUSED, now)
                } else {
                    stillSince = null
                }
            }
            Phase.AUTO_PAUSED -> {
                movingFixes = if (speed != null && speed >= MOVING_MPS) movingFixes + 1 else 0
                if (movingFixes >= 2) run(now, fix)
            }
            else -> Unit
        }
        lastGood = fix
    }

    private fun measure(fix: Fix) {
        val from = anchor
        if (from == null) {
            anchor = fix
            return
        }
        val dt = fix.timeMs - from.timeMs
        if (dt <= 0) return
        val d = distance(from, fix)
        if (d * 1000 / dt > MAX_MPS) {
            // Pojedynczy skok GPS ignorujemy, trwałą zmianę pozycji przyjmujemy bez doliczania.
            if (++outliers >= 3) {
                anchor = fix
                outliers = 0
                gpsWeak = true
            }
            return
        }
        outliers = 0
        if (d >= MIN_STEP_M) {
            distanceM += d
            anchor = fix
        }
    }

    private fun run(now: Long, from: Fix?) {
        phase = Phase.RUNNING
        lastNow = now
        lastGoodAt = now
        anchor = from
        stillSince = null
        movingFixes = 0
        outliers = 0
        samples.clear()
        onSignal(Signal.RESUME)
    }

    private fun enterPause(to: Phase, now: Long) {
        phase = to
        pausedSince = now
        anchor = null
        movingFixes = 0
        onSignal(Signal.PAUSE)
    }

    private fun finish(full: Boolean) {
        phase = Phase.FINISHED
        completed = full
        if (full) onSignal(Signal.END)
    }

    companion object {
        const val START_ACCURACY_M = 20f
        const val MAX_ACCURACY_M = 30f
        const val MIN_STEP_M = 5.0
        const val MAX_MPS = 12.0
        const val STILL_MPS = 0.5
        const val MOVING_MPS = 0.9
        const val AUTO_PAUSE_MS = 5_000L
        const val GPS_LOST_MS = 30_000L
        const val PACE_WINDOW_MS = 30_000L
        const val MAX_PAUSE_MS = 30 * 60_000L

        fun pace(ms: Long, meters: Double): Double? =
            if (meters < 10 || ms <= 0) null else ms / meters

        fun distance(a: Fix, b: Fix): Double {
            val la = Math.toRadians(a.lat)
            val lb = Math.toRadians(b.lat)
            val h = sin((lb - la) / 2).pow(2) +
                cos(la) * cos(lb) * sin(Math.toRadians(b.lon - a.lon) / 2).pow(2)
            return 2 * 6_371_000.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}
