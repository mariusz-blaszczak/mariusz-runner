package pl.mariusz.runner.core

enum class Status { ACTIVE, COMPLETED, INTERRUPTED }

data class Workout(
    val id: Long,
    val startedAt: Long,
    val targetMin: Int,
    val activeMs: Long,
    val distanceM: Double,
    val status: Status,
    val gpsWeak: Boolean,
) {
    /** Tylko pełne biegi z dobrym GPS liczą się do postępu. */
    val comparable get() = status == Status.COMPLETED && !gpsWeak
    val averagePace get() = WorkoutEngine.pace(activeMs, distanceM)
}

data class Comparison(val previous: Workout?, val best: Workout?)

object Progress {
    /** Biegi do wykresu dla jednego czasu, od najstarszego. */
    fun series(all: List<Workout>, targetMin: Int): List<Workout> =
        all.filter { it.comparable && it.targetMin == targetMin }.sortedBy { it.startedAt }

    /** Wcześniejsze biegi, z którymi porównujemy [w]. */
    fun compare(all: List<Workout>, w: Workout): Comparison {
        val earlier = series(all, w.targetMin).filter { it.startedAt < w.startedAt }
        return Comparison(earlier.lastOrNull(), earlier.maxByOrNull { it.distanceM })
    }
}
