package pl.mariusz.runner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager

/** Czujnik kroków: może go nie być w telefonie albo może brakować zgody. */
object Steps {
    const val PERMISSION = Manifest.permission.ACTIVITY_RECOGNITION

    fun sensor(context: Context): Sensor? =
        context.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    fun allowed(context: Context) =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
}
