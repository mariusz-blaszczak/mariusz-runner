package pl.mariusz.runner.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.withContext
import pl.mariusz.runner.Live
import pl.mariusz.runner.Steps
import pl.mariusz.runner.WorkoutHub
import pl.mariusz.runner.app
import pl.mariusz.runner.core.Workout

private enum class Screen { HOME, HISTORY, SETTINGS, STEP_TEST }

@Composable
fun RunnerUi(live: Live?, finishedId: Long?) = RunnerTheme {
    val context = LocalContext.current
    val store = context.app.store
    val revision by store.revision.collectAsState()
    var workouts by remember { mutableStateOf<List<Workout>>(emptyList()) }
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    LaunchedEffect(revision) { workouts = withContext(context.app.io) { store.all() } }

    Box(Modifier.fillMaxSize().background(Ground).systemBarsPadding().imePadding()) {
        val finished = workouts.find { it.id == finishedId }
        when {
            live != null -> {
                BackHandler {}
                WorkoutScreen(live)
            }
            finished != null -> {
                val close = {
                    screen = Screen.HOME
                    WorkoutHub.finishedId.value = null
                }
                BackHandler(onBack = close)
                SummaryScreen(finished, workouts, close)
            }
            screen == Screen.HISTORY -> {
                BackHandler { screen = Screen.HOME }
                HistoryScreen(workouts) { screen = Screen.HOME }
            }
            screen == Screen.SETTINGS -> {
                BackHandler { screen = Screen.HOME }
                SettingsScreen({ screen = Screen.HOME }, { screen = Screen.STEP_TEST })
            }
            screen == Screen.STEP_TEST -> {
                BackHandler { screen = Screen.SETTINGS }
                StepTestScreen { screen = Screen.SETTINGS }
            }
            else -> HomeScreen({ screen = Screen.HISTORY }, { screen = Screen.SETTINGS })
        }
    }
}

@Composable
private fun HomeScreen(onHistory: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val prefs = context.app.prefs
    var text by rememberSaveable { mutableStateOf("${prefs.minutes}") }
    var problem by remember { mutableStateOf<Problem?>(null) }
    var setupSeen by remember { mutableStateOf(prefs.setupSeen) }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..300 }

    fun launch() {
        val m = minutes ?: return
        problem = when {
            !granted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> Problem.PERMISSION
            !context.getSystemService(LocationManager::class.java)
                .isProviderEnabled(LocationManager.GPS_PROVIDER) -> Problem.GPS_OFF
            else -> null
        }
        if (problem != null) return
        prefs.minutes = m
        WorkoutHub.start(context, m)
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { launch() }

    fun start() {
        focus.clearFocus()
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Steps.sensor(context) != null) add(Steps.PERMISSION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filterNot { granted(context, it) }
        if (wanted.isEmpty()) launch() else ask.launch(wanted.toTypedArray())
    }

    fun change(by: Int) {
        focus.clearFocus()
        text = "${((minutes ?: prefs.minutes) + by).coerceIn(1, 300)}"
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Ile minut dziś biegniesz?", fontSize = 24.sp, color = Ink, modifier = Modifier.padding(top = 24.dp))
        BasicTextField(
            value = text,
            onValueChange = { new -> text = new.filter { it in '0'..'9' }.take(3) },
            textStyle = digits(128).copy(color = Yellow, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Ink),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                .semantics { contentDescription = "Czas treningu w minutach" },
        )
        if (minutes == null) Text("Wpisz od 1 do 300 minut.", color = Ink, fontSize = 17.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SmallButton("− 1 min", Modifier.weight(1f)) { change(-1) }
            SmallButton("+ 1 min", Modifier.weight(1f)) { change(1) }
        }
        Spacer(Modifier.height(16.dp))
        BigButton("Start", Modifier.fillMaxWidth()) { start() }
        problem?.let { p ->
            Text(p.text, color = Yellow, fontSize = 17.sp, modifier = Modifier.padding(vertical = 12.dp))
            SmallButton("Otwórz ustawienia") {
                problem = null
                context.startActivity(
                    if (p == Problem.GPS_OFF) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) else appSettings(context),
                )
            }
        }
        if (!setupSeen) {
            Column(
                Modifier.padding(top = 24.dp).fillMaxWidth()
                    .background(Panel, RoundedCornerShape(16.dp)).padding(16.dp),
            ) {
                PhoneSetup()
                SmallButton("Gotowe, ukryj", Modifier.padding(top = 8.dp)) {
                    prefs.setupSeen = true
                    setupSeen = true
                }
            }
        }
        Row(Modifier.padding(top = 24.dp)) {
            SmallButton("Historia", onClick = onHistory)
            Spacer(Modifier.width(12.dp))
            SmallButton("Ustawienia", onClick = onSettings)
        }
    }
}

private enum class Problem(val text: String) {
    PERMISSION("Bez zgody na dokładną lokalizację nie zmierzę dystansu."),
    GPS_OFF("Lokalizacja w telefonie jest wyłączona."),
}

/** Ustawienia MIUI, bez których system ubija pomiar lub chowa ekran na blokadzie. */
@Composable
fun PhoneSetup() {
    val context = LocalContext.current
    Text("Zanim pierwszy raz pobiegniesz", color = Ink, fontSize = 20.sp)
    Text(
        "Na telefonach Xiaomi ustaw w informacjach o aplikacji:\n" +
            "• Autostart: włączony\n" +
            "• Oszczędzanie baterii: bez ograniczeń\n" +
            "• Inne uprawnienia: wyświetlanie na ekranie blokady",
        color = Muted, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp),
    )
    SmallButton("Otwórz informacje o aplikacji") { context.startActivity(appSettings(context)) }
}

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

internal fun appSettings(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
