package io.github.oloko64.morsa.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceMapTest {
    private val count = PieceMap.COUNT
    private val total = count * 1000L

    private fun PieceMap.kept() = List(PieceMap.COUNT, ::keptOf)

    @Test
    fun givesEachShareTheSpaceThatItNeeded() {
        val map = PieceMap().advance(1000, total, 500).advance(3000, total, 900)
        assertEquals(3f, map.done, 0.001f)
        assertEquals(900L, map.packedBytes)
        assertEquals(listOf(0.5f, 0.2f, 0.2f), map.kept().take(3).map { Math.round(it * 1000) / 1000f })
    }

    @Test
    fun addsUpManyUpdatesWithinOneShare() {
        var map = PieceMap()
        for (i in 1..100L) map = map.advance(i * 10, total, i * 3)
        assertEquals(1f, map.done, 0.001f)
        assertEquals(0.3f, map.keptOf(0), 0.001f)
    }

    @Test
    fun spreadsOneUpdateOverEverything() {
        val map = PieceMap().advance(total, total, total / 4)
        assertEquals(count.toFloat(), map.done, 0f)
        map.kept().forEach { assertEquals(0.25f, it, 0.001f) }
    }

    @Test
    fun keepsFullSquaresWhenTheSizeIsUnknown() {
        val map = PieceMap().advance(total / 2, total, null).advance(total, total, null)
        assertNull(map.packedBytes)
        assertEquals(List(count) { 1f }, map.kept())
        assertEquals(count.toFloat(), map.done, 0f)
    }

    @Test
    fun keepsFullSquaresWhenTheSizeIsLate() {
        val map = PieceMap().advance(2000, total, 0).advance(3000, total, 2500)
        assertEquals(listOf(1f, 1f, 1f), map.kept().take(3))
    }

    @Test
    fun staysInRangeWhenDataGrowsOrTheEngineGoesBack() {
        val grown = PieceMap().advance(1000, total, 1300)
        assertEquals(1f, grown.keptOf(0), 0f)
        val back = grown.advance(400, total, 700)
        assertEquals(1f, back.done, 0.001f)
        assertEquals(1300L, back.packedBytes)
        val larger = back.advance(1500, 2 * total, 1400)
        assertEquals(1f, larger.done, 0.001f)
        assertEquals(count.toFloat(), larger.advance(3 * total, total, 1500).done, 0f)
        assertTrue(larger.kept().all { it in 0f..1f })
    }

    @Test
    fun ignoresWorkWithoutContent() {
        val map = PieceMap()
        assertSame(map, map.advance(0, 0, 32))
        assertEquals(0f, map.advance(0, total, 32).done, 0f)
    }

    @Test
    fun estimatesTheTimeAtASteadySpeed() {
        var now = 1_000L
        val timeLeft = TimeLeft { now }
        val estimates = (1..50).map { second ->
            now += 1000
            timeLeft.after(second / 100f)
        }
        assertTrue("Too early", estimates.take(4).all { it == null })
        assertEquals(50_000.0, estimates.last()!!.toDouble(), 100.0)
        now += 50_000
        assertEquals(0L, timeLeft.after(1f))
    }

    @Test
    fun followsAChangeOfSpeedAndSurvivesAStop() {
        var now = 0L
        val timeLeft = TimeLeft { now }
        fun run(from: Int, to: Int, step: Long) = (from + 1..to).map { now += step; timeLeft.after(it / 1000f) }.last()!!
        val fast = run(0, 300, 100)
        val slow = run(300, 500, 1000)
        assertEquals(70_000.0, fast.toDouble(), 1000.0)
        assertEquals(500_000.0, slow.toDouble(), 5000.0)
        now += 60_000
        assertTrue(timeLeft.after(0.5f)!! > slow)
        assertTrue(timeLeft.after(0.5f)!! > 0)
    }

    @Test
    fun waitsForEnoughProgress() {
        var now = 0L
        val timeLeft = TimeLeft { now }
        now = 60_000
        assertNull(timeLeft.after(0f))
        assertNull(timeLeft.after(0.02f))
    }
}
