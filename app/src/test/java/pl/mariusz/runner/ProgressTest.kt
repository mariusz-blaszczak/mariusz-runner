package pl.mariusz.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.mariusz.runner.core.Format
import pl.mariusz.runner.core.Progress
import pl.mariusz.runner.core.ReminderPlan
import pl.mariusz.runner.core.Status
import pl.mariusz.runner.core.Workout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ProgressTest {
    private fun w(id: Long, min: Int, m: Double, s: Status = Status.COMPLETED, weak: Boolean = false) =
        Workout(id, id * 1000, min, min * 60_000L, m, s, weak)

    @Test fun `porownuje tylko pelne biegi o tym samym czasie`() {
        val all = listOf(
            w(1, 30, 5200.0), w(2, 30, 4900.0), w(3, 20, 9000.0),
            w(4, 30, 9000.0, Status.INTERRUPTED), w(5, 30, 9000.0, weak = true),
            w(6, 30, 5000.0), w(7, 30, 9000.0),
        )
        val c = Progress.compare(all, all[5])
        assertEquals(2L, c.previous?.id)
        assertEquals(1L, c.best?.id)
        assertNull(Progress.compare(all, all[2]).previous)
    }

    @Test fun `przypomnienie dzien po treningu i potem codziennie`() {
        val mon = LocalDate.of(2026, 12, 14)
        val at = LocalTime.of(19, 0)
        val tue = mon.plusDays(1).atTime(at)
        assertEquals(tue, ReminderPlan.next(mon, mon.atTime(20, 0), at))
        assertEquals(tue, ReminderPlan.next(mon, mon.plusDays(1).atTime(18, 59), at))
        assertEquals(tue.plusDays(1), ReminderPlan.next(mon, tue, at))
        assertNull(ReminderPlan.next(null, LocalDateTime.now(), at))
    }

    @Test fun formatowanie() {
        assertEquals("5,20", Format.km(5200.0))
        assertEquals("30:00", Format.clock(1_800_000))
        assertEquals("0:01", Format.clock(1))
        assertEquals("5:46", Format.pace(346.0))
        assertEquals("–", Format.pace(null))
        assertEquals("o 300 m więcej", Format.difference(300.0))
        assertEquals("o 20 m mniej", Format.difference(-20.0))
    }
}
