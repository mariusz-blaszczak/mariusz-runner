package pl.mariusz.runner.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.mariusz.runner.BuildConfig
import pl.mariusz.runner.Reminders
import pl.mariusz.runner.RunnerApp
import pl.mariusz.runner.Steps
import pl.mariusz.runner.app
import java.time.LocalDate

private const val RELEASES = "https://github.com/mariusz-blaszczak/mariusz-runner/releases/latest"

/** Praca na pliku w tle, z komunikatem o wyniku. */
private fun RunnerApp.fileJob(work: () -> String) {
    scope.launch {
        val message = runCatching(work).getOrElse { "Nie udało się: ${it.message}" }
        Reminders.schedule(this@fileJob)
        withContext(Dispatchers.Main) { Toast.makeText(this@fileJob, message, Toast.LENGTH_LONG).show() }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onStepTest: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val prefs = app.prefs
    var remind by remember { mutableStateOf(prefs.remind) }
    var time by remember { mutableStateOf(prefs.remindHour to prefs.remindMinute) }
    var autoPause by remember { mutableStateOf(prefs.autoPause) }
    val hasSteps = remember { Steps.sensor(context) != null }
    var stepsAllowed by remember { mutableStateOf(Steps.allowed(context)) }
    val askSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        stepsAllowed = ok
        // Po dwóch odmowach Android nie pyta ponownie, zostają ustawienia aplikacji.
        if (!ok) context.startActivity(appSettings(context))
    }
    fun reschedule() {
        app.scope.launch { Reminders.schedule(app) }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.fileJob {
            app.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { app.store.export(it) }
            "Historia zapisana"
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.fileJob {
            val n = app.contentResolver.openInputStream(uri)!!.bufferedReader().use { app.store.importFrom(it) }
            "Dodane treningi: $n"
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Header("Ustawienia", onBack)

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Automatyczna pauza", color = Ink, fontSize = 20.sp)
                Text(
                    "Włącza się, gdy staniesz. Kończy ją dopiero bieg, marsz nie. Zmiana działa od następnego treningu.",
                    color = Muted, fontSize = 16.sp,
                )
            }
            Switch(autoPause, {
                autoPause = it
                prefs.autoPause = it
            })
        }
        if (!hasSteps) {
            Text(
                "Ten telefon nie ma czujnika kroków, więc wolny bieg może nie zakończyć pauzy.",
                color = Yellow, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp),
            )
        } else if (!stepsAllowed) {
            Text(
                "Bez zgody na aktywność fizyczną nie liczę kroków, więc wolny bieg może nie zakończyć pauzy.",
                color = Yellow, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp),
            )
            SmallButton("Zezwól na liczenie kroków") { askSteps.launch(Steps.PERMISSION) }
        }
        SmallButton("Test czujnika kroków", Modifier.padding(top = 8.dp), onClick = onStepTest)
        Spacer(Modifier.height(32.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Przypomnienia", color = Ink, fontSize = 20.sp)
                Text("Dzień po treningu, potem codziennie do następnego.", color = Muted, fontSize = 16.sp)
            }
            Switch(remind, {
                remind = it
                prefs.remind = it
                reschedule()
            })
        }
        if (remind) SmallButton("Godzina: %d:%02d".format(time.first, time.second), Modifier.padding(top = 8.dp)) {
            TimePickerDialog(context, { _, h, m ->
                time = h to m
                prefs.remindHour = h
                prefs.remindMinute = m
                reschedule()
            }, time.first, time.second, true).show()
        }

        Spacer(Modifier.height(32.dp))
        Text("Kopia historii", color = Ink, fontSize = 20.sp)
        Text(
            "Plik zawiera trasy Twoich biegów, więc nie udostępniaj go publicznie.",
            color = Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp),
        )
        SmallButton("Zapisz do pliku") { export.launch("mariusz-runner-historia-${LocalDate.now()}.json") }
        Spacer(Modifier.height(8.dp))
        SmallButton("Wczytaj z pliku") { restore.launch(arrayOf("*/*")) }

        Spacer(Modifier.height(32.dp))
        PhoneSetup()

        Spacer(Modifier.height(32.dp))
        Text("Aktualizacje", color = Ink, fontSize = 20.sp)
        Text(
            "Masz wersję ${BuildConfig.VERSION_NAME}. Jeśli na stronie jest nowsza, pobierz plik APK i otwórz go. Historia zostanie.",
            color = Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp),
        )
        SmallButton("Zobacz najnowszą wersję", Modifier.padding(bottom = 24.dp)) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)))
        }
    }
}
