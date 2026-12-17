package pl.mariusz.runner.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

object ReminderPlan {
    /** Pierwsze przypomnienie dzień po treningu, potem codziennie. Bez treningów: brak. */
    fun next(lastWorkout: LocalDate?, now: LocalDateTime, at: LocalTime): LocalDateTime? {
        if (lastWorkout == null) return null
        val first = lastWorkout.plusDays(1).atTime(at)
        if (first.isAfter(now)) return first
        val today = now.toLocalDate().atTime(at)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }
}
