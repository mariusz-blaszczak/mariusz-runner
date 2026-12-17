package pl.mariusz.runner

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.VibrationEffect
import android.os.Vibrator
import pl.mariusz.runner.core.Signal

/** Dźwięk tylko przy włączonym dzwonku, wibracja zawsze. */
class Signals(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)

    fun play(signal: Signal) {
        val pattern = when (signal) {
            Signal.PAUSE -> longArrayOf(0, 150, 120, 150)
            Signal.RESUME -> longArrayOf(0, 450)
            Signal.STILL_PAUSED -> longArrayOf(0, 80, 80, 80, 80, 80, 80, 80, 80, 80)
            Signal.END -> longArrayOf(0, 800, 300, 800, 300, 800)
        }
        // Kategoria alarmu, bo inaczej system pomija wibracje przy wyciszeniu.
        vibrator.vibrate(
            VibrationEffect.createWaveform(pattern, -1),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
        )
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val sound = when (signal) {
            Signal.PAUSE -> R.raw.pause
            Signal.RESUME -> R.raw.resume
            Signal.STILL_PAUSED -> R.raw.still
            Signal.END -> R.raw.end
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        MediaPlayer.create(context, sound, attributes, audio.generateAudioSessionId())?.apply {
            setOnCompletionListener { it.release() }
            start()
        }
    }
}
