package pl.mariusz.runner.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pl.mariusz.runner.Steps
import java.util.Locale

/** Zdarzenia odebrane w tej samej chwili co poprzednie to jedna paczka. */
private const val SAME_BATCH_MS = 50L

/** Liczby z jednego czujnika od wejścia na ekran albo od zerowania. */
private data class Stats(
    val events: Int = 0,
    val counterStart: Float? = null,
    val counterNow: Float? = null,
    val lastDelayMs: Long? = null,
    val maxDelayMs: Long? = null,
    val lastAt: Long? = null,
    val batch: Int = 0,
    val maxBatch: Int = 0,
    /** Czasy odbioru, do liczenia kroków z ostatnich 6 sekund. */
    val received: List<Long> = emptyList(),
) {
    fun add(event: SensorEvent, at: Long): Stats {
        val delayMs = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        val batch = if (lastAt != null && at - lastAt <= SAME_BATCH_MS) batch + 1 else 1
        return copy(
            events = events + 1,
            counterStart = counterStart ?: event.values[0],
            counterNow = event.values[0],
            lastDelayMs = delayMs,
            maxDelayMs = maxOf(maxDelayMs ?: delayMs, delayMs),
            lastAt = at,
            batch = batch,
            maxBatch = maxOf(maxBatch, batch),
            received = received.filter { it > at - 6_000 } + at,
        )
    }
}

/** Tymczasowy ekran do sprawdzenia, czy i kiedy telefon podaje kroki (issue #3). */
@Composable
fun StepTestScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val sensors = remember { context.getSystemService(SensorManager::class.java) }
    val detector = remember { sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) }
    val counter = remember { sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    var detected by remember { mutableStateOf(Stats()) }
    var counted by remember { mutableStateOf(Stats()) }
    var registered by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var flushing by remember { mutableStateOf(false) }
    var flushAsked by remember { mutableIntStateOf(0) }
    var flushRefused by remember { mutableIntStateOf(0) }
    var flushDone by remember { mutableIntStateOf(0) }
    val listener = remember {
        object : SensorEventListener2 {
            override fun onSensorChanged(event: SensorEvent) {
                val at = SystemClock.elapsedRealtime()
                if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) detected = detected.add(event, at)
                else counted = counted.add(event, at)
            }

            override fun onFlushCompleted(sensor: Sensor) {
                flushDone++
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
    }
    fun reset() {
        detected = Stats()
        counted = Stats()
        flushAsked = 0
        flushRefused = 0
        flushDone = 0
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val allowed = Steps.allowed(context)
        // Te same ustawienia co w WorkoutService.
        val okDetector = detector != null && allowed &&
            sensors.registerListener(listener, detector, SensorManager.SENSOR_DELAY_NORMAL, 0)
        val okCounter = counter != null && allowed &&
            sensors.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL, 0)
        registered = "Zgoda: ${yes(allowed)}, detektor zarejestrowany: ${yes(okDetector)}, " +
            "licznik zarejestrowany: ${yes(okCounter)}"
        onDispose {
            sensors.unregisterListener(listener)
            view.keepScreenOn = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    // Prośba, by czujnik od razu oddał kroki ze swojego bufora.
    LaunchedEffect(flushing) {
        while (flushing) {
            flushAsked++
            if (!sensors.flush(listener)) flushRefused++
            delay(1_000)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Header("Test kroków", onBack)
        Line("Zrób 30 kroków, patrząc na ekran, a potem zrób zrzut ekranu. Powtórz z włączonym wymuszaniem odbioru.", Muted)
        Line(registered, Muted)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Wymuszaj odbiór co 1 s", color = Ink, fontSize = 20.sp, modifier = Modifier.weight(1f))
            Switch(flushing, {
                flushing = it
                reset()
            })
        }
        if (flushing) Line("Prośby: $flushAsked, odrzucone: $flushRefused, wykonane: $flushDone", Ink)
        Spacer(Modifier.height(16.dp))
        Block("Detektor kroków (używa go trening)", detector, detected, now)
        Spacer(Modifier.height(16.dp))
        Block("Licznik kroków", counter, counted, now)
        Spacer(Modifier.height(24.dp))
        SmallButton("Zeruj", Modifier.padding(bottom = 24.dp)) { reset() }
    }
}

@Composable
private fun Block(title: String, sensor: Sensor?, s: Stats, now: Long) {
    Text(title, color = Ink, fontSize = 20.sp)
    if (sensor == null) {
        Line("Brak czujnika", Yellow)
        return
    }
    Line("${sensor.name}, ${sensor.vendor}, wersja ${sensor.version}", Muted)
    Line("Budzi telefon: ${yes(sensor.isWakeUpSensor)}, bufor: ${sensor.fifoMaxEventCount}", Muted)
    Line("Zdarzenia: ${s.events}", Yellow)
    if (s.counterStart != null && sensor.type == Sensor.TYPE_STEP_COUNTER) {
        Line("Kroki według licznika: ${(s.counterNow!! - s.counterStart).toInt()}", Yellow)
    }
    Line("W ostatnich 6 s: ${s.received.count { it > now - 6_000 }}", Ink)
    Line("Od ostatniego: ${s.lastAt?.let { ms(now - it) } ?: "-"}", Ink)
    Line("Opóźnienie: ostatnie ${s.lastDelayMs?.let(::ms) ?: "-"}, największe ${s.maxDelayMs?.let(::ms) ?: "-"}", Ink)
    Line("Największa paczka: ${s.maxBatch}", Ink)
}

@Composable
private fun Line(text: String, color: Color) =
    Text(text, color = color, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))

private fun yes(b: Boolean) = if (b) "tak" else "nie"

private fun ms(v: Long) = if (v in -9_999..9_999) "$v ms" else String.format(Locale.ROOT, "%.1f s", v / 1000.0)
