package pl.mariusz.runner

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import pl.mariusz.runner.ui.RunnerUi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            val live by WorkoutHub.live.collectAsState()
            val finishedId by WorkoutHub.finishedId.collectAsState()
            val overLock = live != null || finishedId != null
            // Nad blokadą widać tylko trwający trening i jego podsumowanie.
            LaunchedEffect(overLock) { setShowWhenLocked(overLock) }
            RunnerUi(live, finishedId)
        }
    }
}
