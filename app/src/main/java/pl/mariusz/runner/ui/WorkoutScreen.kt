package pl.mariusz.runner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.mariusz.runner.Live
import pl.mariusz.runner.WorkoutHub
import pl.mariusz.runner.WorkoutService
import pl.mariusz.runner.core.Format
import pl.mariusz.runner.core.Phase
import pl.mariusz.runner.core.Progress
import pl.mariusz.runner.core.Status
import pl.mariusz.runner.core.Workout

@Composable
fun WorkoutScreen(live: Live) {
    val context = LocalContext.current
    fun send(action: String) = WorkoutHub.send(context, action)

    if (live.phase == Phase.WAITING_GPS) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Szukam GPS", color = Yellow, style = digits(48))
            Text(
                "Stań pod otwartym niebem. Trening na ${live.targetMin} min ruszy sam, gdy pozycja będzie " +
                    "dokładna. Usłyszysz dzwonek lub poczujesz wibrację.",
                color = Ink, fontSize = 19.sp, lineHeight = 27.sp, modifier = Modifier.padding(vertical = 16.dp),
            )
            BigButton("Biegnij bez czekania", Modifier.fillMaxWidth()) { send(WorkoutService.SKIP) }
            Text(
                "Dystans będzie wtedy niedokładny, a bieg nie wejdzie do porównań.",
                color = Muted, fontSize = 16.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
            SmallButton("Anuluj") { send(WorkoutService.FINISH) }
        }
        return
    }

    val paused = live.phase == Phase.PAUSED || live.phase == Phase.AUTO_PAUSED
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(
            when (live.phase) {
                Phase.PAUSED -> "Pauza"
                Phase.AUTO_PAUSED -> "Pauza, pobiegnij, aby wznowić"
                else -> "Zostało"
            },
            color = if (paused) Yellow else Muted, fontSize = 22.sp,
        )
        Text(Format.clock(live.remainingMs), color = Yellow, style = digits(96), maxLines = 1)
        Spacer(Modifier.height(20.dp))
        Text(Format.km(live.distanceM), color = Ink, style = digits(84), maxLines = 1)
        Text("kilometrów", color = Muted, fontSize = 20.sp)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth()) {
            Figure("Tempo teraz, min/km", Format.pace(live.currentPace), Modifier.weight(1f))
            Figure("Średnie, min/km", Format.pace(live.averagePace), Modifier.weight(1f))
        }
        live.cadence?.let {
            Text(
                "Kroki na minutę: $it",
                color = Ink, fontSize = 20.sp, modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (live.gpsWeak) Text(
            "Słaby GPS, dystans jest niedokładny.",
            color = Yellow, fontSize = 17.sp, modifier = Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.weight(1f))
        BigButton(if (paused) "Wznów" else "Pauza", Modifier.fillMaxWidth().height(112.dp)) {
            send(if (paused) WorkoutService.RESUME else WorkoutService.PAUSE)
        }
        Spacer(Modifier.height(16.dp))
        HoldButton("Przytrzymaj, aby zakończyć") { send(WorkoutService.FINISH) }
    }
}

@Composable
fun Figure(label: String, value: String, modifier: Modifier = Modifier) = Column(modifier) {
    Text(value, color = Ink, style = digits(44), maxLines = 1)
    Text(label, color = Muted, fontSize = 15.sp)
}

@Composable
private fun HoldButton(text: String, onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp)).background(Panel)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onLongClick { done(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        for (i in 1..24) {
                            delay(50)
                            progress = i / 24f
                        }
                        done()
                    }
                    tryAwaitRelease()
                    job.cancel()
                    progress = 0f
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(progress).background(Brick))
        Text(text, color = Ink, fontSize = 18.sp)
    }
}

@Composable
fun SummaryScreen(w: Workout, all: List<Workout>, onClose: () -> Unit) {
    val comparison = Progress.compare(all, w)
    val previous = comparison.previous
    val best = comparison.best
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(
            if (w.status == Status.COMPLETED) "Koniec, ${w.targetMin} min" else "Trening przerwany",
            color = Ink, fontSize = 26.sp, modifier = Modifier.padding(top = 24.dp),
        )
        Text(Format.km(w.distanceM), color = Yellow, style = digits(112), maxLines = 1)
        Text("kilometrów", color = Muted, fontSize = 20.sp)
        Row(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
            Figure("Czas biegu", Format.clock(w.activeMs), Modifier.weight(1f))
            Figure("Średnie, min/km", Format.pace(w.averagePace), Modifier.weight(1f))
        }
        val lines = when {
            w.gpsWeak -> listOf("GPS był słaby, więc dystans jest niedokładny i nie liczy się do porównań.")
            w.status != Status.COMPLETED -> listOf("Przerwane treningi nie liczą się do porównań.")
            previous == null || best == null ->
                listOf("To Twój pierwszy pełny bieg na ${w.targetMin} min. Następny porównam z tym.")
            else -> listOf(
                "Poprzednio: ${Format.km(previous.distanceM)} km, dziś ${Format.difference(w.distanceM - previous.distanceM)}.",
                if (w.distanceM > best.distanceM) {
                    "Nowy rekord na ${w.targetMin} min!"
                } else {
                    "Rekord: ${Format.km(best.distanceM)} km, dziś ${Format.difference(w.distanceM - best.distanceM)}."
                },
            )
        }
        lines.forEach { Text(it, color = Ink, fontSize = 20.sp, lineHeight = 28.sp) }
        Spacer(Modifier.height(32.dp))
        BigButton("Zamknij", Modifier.fillMaxWidth(), onClose)
    }
}
