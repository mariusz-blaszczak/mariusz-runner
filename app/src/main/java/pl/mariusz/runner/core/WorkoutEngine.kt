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

enum class Signal { PAUSE, RESUME, STILL_PAUSED, END }

/** Logika treningu bez zależności od Androida. Wszystkie wywołania z jednego wątku. */
class WorkoutEngine(
    val targetMs: Long,
    private val autoPause: Boolean = true,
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
    private var stillDistance = 0.0
    private var remindedAt = 0L

    /** Początek nieprzerwanego ciągu biegowych prędkości z GPS. */
    private var fastSince: Long? = null
    private val steps = ArrayDeque<Long>()
    private val pausedFixes = ArrayDeque<Fix>()
    private var outliers = 0
    private var anchor: Fix? = null
    private var lastGood: Fix? = null
    private val lastGoodFixTime get() = lastGood?.timeMs ?: 0L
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

    /** Kroki na minutę z ostatnich sekund, 0 podczas stania. */
    val cadence: Int
        get() {
            val recent = steps.filter { it > lastNow - RUN_WINDOW_MS }
            if (recent.size < 4 || lastNow - recent.last() > 2_000) return 0
            val span = recent.last() - recent.first()
            return if (span <= 0) 0 else ((recent.size - 1) * 60_000L / span).toInt()
        }

    fun onStep(timeMs: Long, now: Long) {
        advance(now)
        steps.addLast(timeMs)
        while (timeMs - steps.first() > STEP_MEMORY_MS) steps.removeFirst()
        resumeIfRunning(now)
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
            Phase.PAUSED, Phase.AUTO_PAUSED -> {
                if (now - pausedSince >= MAX_PAUSE_MS) {
                    finish(false)
                    return
                }
                val every = if (runningSince(now) != null) REMIND_RUNNING_MS else REMIND_MS
                if (now - remindedAt >= every) {
                    remindedAt = now
                    onSignal(Signal.STILL_PAUSED)
                }
            }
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
        val gap = fix.timeMs - (lastGood?.timeMs ?: 0) > MAX_FIX_GAP_MS
        fastSince = if (speed != null && speed >= RUN_MPS) fastSince?.takeIf { !gap } ?: fix.timeMs else null
        lastGood = fix
        when (phase) {
            Phase.WAITING_GPS -> if (fix.accuracyM <= START_ACCURACY_M) run(now, fix)
            Phase.RUNNING -> {
                lastGoodAt = now
                measure(fix)
                if (speed != null && speed < STILL_MPS) checkStill(fix, now) else stillSince = null
            }
            Phase.AUTO_PAUSED -> {
                pausedFixes.addLast(fix)
                while (fix.timeMs - pausedFixes.first().timeMs > STEP_MEMORY_MS) pausedFixes.removeFirst()
                resumeIfRunning(now)
            }
            else -> Unit
        }
    }

    /** GPS mówi, że stoisz. Jeśli kroki temu przeczą, to marsz ze złym GPS, a nie postój. */
    private fun checkStill(fix: Fix, now: Long) {
        if (!autoPause) return
        val since = stillSince ?: fix.timeMs.also {
            stillSince = it
            stillDistance = distanceM
        }
        val still = fix.timeMs - since
        if (still < AUTO_PAUSE_MS) return
        // Pierwsza sekunda to jeszcze hamowanie, a kilka kroków w miejscu nie przerywa postoju.
        val made = steps.count { it > since + 1_000 }
        if (made * 1_000L > still - 1_000) {
            stillSince = null
            return
        }
        activeMs = (activeMs - still).coerceAtLeast(0)
        distanceM = stillDistance
        enterPause(Phase.AUTO_PAUSED, now)
    }

    /** Chwila, od której trwa bieg, albo null. Liczy się tylko to, co po rozpoczęciu pauzy. */
    private fun runningSince(now: Long): Long? {
        val recent = steps.filter { it > now - RUN_WINDOW_MS && it >= pausedSince }
        if (recent.size >= RUN_STEPS) return recent.first()
        // Prędkość musi być świeża: po utracie GPS stary odczyt niczego nie dowodzi.
        val last = lastGoodFixTime
        return fastSince?.takeIf { last - it >= RUN_WINDOW_MS && now - last <= MAX_FIX_GAP_MS }
    }

    private fun resumeIfRunning(now: Long) {
        if (phase != Phase.AUTO_PAUSED) return
        val since = (runningSince(now) ?: return).coerceAtLeast(pausedSince)
        val missed = pausedFixes.filter { it.timeMs >= since }
        run(now, null)
        // Rozpoznanie biegu trwa kilka sekund, więc doliczamy je wstecz.
        activeMs = (activeMs + now - since).coerceAtMost(targetMs)
        missed.forEach(::measure)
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
        fastSince = null
        pausedFixes.clear()
        outliers = 0
        samples.clear()
        onSignal(Signal.RESUME)
    }

    private fun enterPause(to: Phase, now: Long) {
        phase = to
        pausedSince = now
        remindedAt = now
        anchor = null
        fastSince = null
        pausedFixes.clear()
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

        /** Ok. 7:35 min/km, szybciej niż marsz. Wolniejszy bieg rozpoznają kroki. */
        const val RUN_MPS = 2.2
        const val RUN_WINDOW_MS = 6_000L

        /** 14 kroków w 6 sekund to 140 na minutę. Marsz ma zwykle 100–120. */
        const val RUN_STEPS = 14
        const val MAX_FIX_GAP_MS = 3_000L
        const val STEP_MEMORY_MS = 15_000L
        const val REMIND_MS = 120_000L
        const val REMIND_RUNNING_MS = 30_000L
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
