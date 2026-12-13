package dev.caraalink.link

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.ArrayDeque

class DropUnstartedTest {
    private fun chunk(id: Int, first: Boolean) = Queued(byteArrayOf(id.toByte()), first = first)
    private fun ids(q: ArrayDeque<Queued>) = q.map { it.bytes[0].toInt() }

    @Test
    fun keepsTheRestOfAHalfSentFrame() {
        val q = ArrayDeque(listOf(chunk(2, false), chunk(3, false), chunk(4, true), chunk(5, false)))
        dropUnstarted(q)
        assertEquals(listOf(2, 3), ids(q))
    }

    @Test
    fun dropsFramesThatHaveNotStarted() {
        val q = ArrayDeque(listOf(chunk(1, true), chunk(2, false), chunk(3, true)))
        dropUnstarted(q)
        assertEquals(emptyList<Int>(), ids(q))
    }
}
