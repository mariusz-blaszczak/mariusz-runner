package pl.mariusz.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.mariusz.runner.core.Fix
import pl.mariusz.runner.core.Phase
import pl.mariusz.runner.core.Signal
import pl.mariusz.runner.core.WorkoutEngine

class WorkoutEngineTest {
    private val signals = mutableListOf<Signal>()
    private var now = 1_000_000L
    private var north = 0.0

    private fun engine(minutes: Int) = WorkoutEngine(minutes * 60_000L) { signals += it }

    private fun fix(speed: Double, acc: Float = 5f) =
        Fix(now, 52.0 + north / 111_194.93, 21.0, acc, speed.toFloat())

    private fun WorkoutEngine.move(seconds: Int, speed: Double, acc: Float = 5f) = repeat(seconds) {
        now += 1000
        north += speed
        onFix(fix(speed, acc), now)
    }

    private fun WorkoutEngine.silence(seconds: Int) = repeat(seconds) {
        now += 1000
        advance(now)
    }

    private fun WorkoutEngine.lock() = onFix(fix(0.0), now)

    @Test fun `czeka na dokladny GPS`() {
        val e = engine(10)
        e.move(20, 3.0, acc = 25f)
        assertEquals(Phase.WAITING_GPS, e.phase)
        assertEquals(0, e.activeMs)
        e.lock()
        assertEquals(Phase.RUNNING, e.phase)
        assertFalse(e.gpsWeak)
    }

    @Test fun `konczy sie dokladnie po zadanym czasie`() {
        val e = engine(1)
        e.lock()
        e.move(90, 3.0)
        assertEquals(Phase.FINISHED, e.phase)
        assertTrue(e.completed)
        assertEquals(60_000, e.activeMs)
        assertEquals(180.0, e.distanceM, 8.0)
        assertEquals(1, signals.count { it == Signal.END })
    }

    @Test fun `postoj wlacza pauze a ruch ja konczy`() {
        val e = engine(10)
        e.lock()
        e.move(30, 3.0)
        e.move(20, 0.0)
        assertEquals(Phase.AUTO_PAUSED, e.phase)
        val stopped = e.activeMs
        assertTrue(stopped <= 37_000)
        e.move(2, 3.0)
        assertEquals(Phase.RUNNING, e.phase)
        assertEquals(stopped, e.activeMs)
        assertEquals(listOf(Signal.RESUME, Signal.PAUSE, Signal.RESUME), signals)
    }

    @Test fun `marsz nie wlacza pauzy`() {
        val e = engine(10)
        e.lock()
        e.move(120, 1.2)
        assertEquals(Phase.RUNNING, e.phase)
    }

    @Test fun `reczna pauza nie konczy sie od ruchu i nie liczy dystansu`() {
        val e = engine(10)
        e.lock()
        e.move(30, 3.0)
        e.pause(now)
        val d = e.distanceM
        e.move(60, 3.0)
        assertEquals(Phase.PAUSED, e.phase)
        e.resume(now)
        e.move(1, 3.0)
        assertEquals(d, e.distanceM, 0.001)
    }

    @Test fun `zapomniana pauza konczy trening jako przerwany`() {
        val e = engine(10)
        e.lock()
        e.move(10, 3.0)
        e.pause(now)
        e.silence(30 * 60)
        assertEquals(Phase.FINISHED, e.phase)
        assertFalse(e.completed)
        assertFalse(Signal.END in signals)
    }

    @Test fun `pominiecie GPS oznacza niedokladny dystans`() {
        val e = engine(10)
        e.skipGps(now)
        assertEquals(Phase.RUNNING, e.phase)
        assertTrue(e.gpsWeak)
    }

    @Test fun `dluga utrata sygnalu oznacza niedokladny dystans`() {
        val e = engine(10)
        e.lock()
        e.silence(25)
        assertFalse(e.gpsWeak)
        e.silence(10)
        assertTrue(e.gpsWeak)
        assertEquals(Phase.RUNNING, e.phase)
    }

    @Test fun `pojedynczy skok GPS jest pomijany`() {
        val e = engine(10)
        e.lock()
        e.move(10, 3.0)
        now += 1000
        north += 500
        e.onFix(fix(3.0), now)
        north -= 500
        e.move(10, 3.0)
        assertTrue(e.distanceM < 70)
        assertFalse(e.gpsWeak)
    }

    @Test fun `tempo odpowiada predkosci`() {
        val e = engine(10)
        e.lock()
        e.move(120, 2.5) // 2,5 m/s = 6:40 min/km
        assertEquals(400.0, e.averagePace!!, 20.0)
        assertNotNull(e.currentPace)
        assertEquals(400.0, e.currentPace!!, 50.0)
    }
}
