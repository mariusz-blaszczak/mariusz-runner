package pl.mariusz.runner.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Format {
    private val pl = Locale("pl", "PL")

    fun km(meters: Double): String = String.format(pl, "%.2f", meters / 1000)

    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return String.format(pl, "%d:%02d", s / 60, s % 60)
    }

    fun pace(secPerKm: Double?): String {
        val s = secPerKm?.roundToInt() ?: return "–"
        return if (s >= 3600) "–" else String.format(pl, "%d:%02d", s / 60, s % 60)
    }

    fun difference(meters: Double): String {
        val m = meters.roundToInt()
        return when {
            m == 0 -> "tyle samo"
            m > 0 -> "o $m m więcej"
            else -> "o ${abs(m)} m mniej"
        }
    }
}
