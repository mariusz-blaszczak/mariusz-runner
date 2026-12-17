package pl.mariusz.runner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pl.mariusz.runner.Reminders
import pl.mariusz.runner.app
import pl.mariusz.runner.core.Format
import pl.mariusz.runner.core.Progress
import pl.mariusz.runner.core.Status
import pl.mariusz.runner.core.Workout
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale("pl", "PL"))

private fun date(w: Workout) = dateFormat.format(Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.systemDefault()))

@Composable
fun HistoryScreen(all: List<Workout>, onBack: () -> Unit) {
    val context = LocalContext.current
    val targets = all.map { it.targetMin }.distinct().sorted()
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<Workout?>(null) }
    val target = chosen?.takeIf { it in targets } ?: all.firstOrNull()?.targetMin

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        item { Header("Historia", onBack) }
        if (target == null) {
            item { Text("Tu pojawi się Twój pierwszy trening.", color = Muted, fontSize = 19.sp) }
            return@LazyColumn
        }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                targets.forEach { t ->
                    FilterChip(t == target, { chosen = t }, { Text("$t min", fontSize = 16.sp) })
                }
            }
            Chart(Progress.series(all, target), target)
        }
        items(all.filter { it.targetMin == target }, key = { it.id }) { w ->
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${Format.km(w.distanceM)} km", color = Ink, style = digits(26))
                    Text("${date(w)}, średnio ${Format.pace(w.averagePace)} min/km", color = Muted, fontSize = 15.sp)
                    if (w.status == Status.INTERRUPTED) {
                        Text("Przerwany po ${Format.clock(w.activeMs)}", color = Yellow, fontSize = 15.sp)
                    }
                    if (w.gpsWeak) Text("Słaby GPS, dystans niedokładny", color = Yellow, fontSize = 15.sp)
                }
                TextButton({ deleting = w }) { Text("Usuń", color = Muted, fontSize = 16.sp) }
            }
            HorizontalDivider(color = Panel)
        }
    }

    deleting?.let { w ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Usunąć trening?") },
            text = { Text("${date(w)}, ${Format.km(w.distanceM)} km. Tego nie da się cofnąć.") },
            confirmButton = {
                TextButton({
                    deleting = null
                    val app = context.app
                    app.scope.launch {
                        app.store.delete(w.id)
                        Reminders.schedule(app)
                    }
                }) { Text("Usuń") }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Zostaw") } },
        )
    }
}

@Composable
fun Header(title: String, onBack: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, color = Ink, fontSize = 32.sp, modifier = Modifier.weight(1f))
    SmallButton("Wróć", onClick = onBack)
}

@Composable
private fun Chart(series: List<Workout>, target: Int) {
    val best = series.maxByOrNull { it.distanceM }
    if (best == null) {
        Text(
            "Brak pełnych biegów na $target min z dobrym GPS.",
            color = Muted, fontSize = 17.sp, modifier = Modifier.padding(vertical = 16.dp),
        )
        return
    }
    val low = series.minOf { it.distanceM }
    Text(
        "Rekord na $target min: ${Format.km(best.distanceM)} km",
        color = Yellow, fontSize = 20.sp, modifier = Modifier.padding(top = 12.dp),
    )
    if (series.size < 2) {
        Text("Wykres pojawi się po drugim biegu.", color = Muted, fontSize = 16.sp)
        return
    }
    Canvas(
        Modifier.fillMaxWidth().height(180.dp).padding(vertical = 16.dp).semantics {
            contentDescription = "Dystans w kolejnych biegach: " + series.joinToString { Format.km(it.distanceM) + " km" }
        },
    ) {
        val pad = 8.dp.toPx()
        val span = (best.distanceM - low).coerceAtLeast(1.0)
        val dots = series.mapIndexed { i, w ->
            Offset(
                pad + (size.width - 2 * pad) * i / (series.size - 1),
                pad + (size.height - 2 * pad) * ((best.distanceM - w.distanceM) / span).toFloat(),
            )
        }
        dots.zipWithNext { a, b -> drawLine(Brick, a, b, 3.dp.toPx()) }
        dots.forEachIndexed { i, p ->
            val record = series[i].id == best.id
            drawCircle(if (record) Yellow else Ink, (if (record) 7 else 4).dp.toPx(), p)
        }
    }
    Text(
        "Od najstarszego do najnowszego. Najniższy punkt: ${Format.km(low)} km.",
        color = Muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 12.dp),
    )
}
