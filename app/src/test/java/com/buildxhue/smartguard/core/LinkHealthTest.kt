package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.link.DisconnectCause
import com.buildxhue.smartguard.core.link.ReconnectBackoff
import com.buildxhue.smartguard.core.link.ReconnectPolicy
import com.buildxhue.smartguard.core.link.SequenceOutcome
import com.buildxhue.smartguard.core.link.SequenceTracker
import com.buildxhue.smartguard.core.link.StalenessPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LinkHealthTest {

    @Test fun sequenceInOrderAndGaps() {
        val t = SequenceTracker()
        assertEquals(SequenceOutcome.FIRST, t.onPacket(10, 10))
        assertEquals(SequenceOutcome.IN_ORDER, t.onPacket(11, 11))
        assertEquals(SequenceOutcome.GAP, t.onPacket(15, 15))
        assertEquals(3L, t.missed)
        assertEquals(3L, t.received)
        assertEquals(50.0, t.lossPercent, 1e-9)
    }

    @Test fun sequenceWrapsAroundUint16() {
        val t = SequenceTracker()
        t.onPacket(0xFFFE, 100)
        assertEquals(SequenceOutcome.IN_ORDER, t.onPacket(0xFFFF, 101))
        assertEquals(SequenceOutcome.IN_ORDER, t.onPacket(0x0000, 102))
        assertEquals(SequenceOutcome.GAP, t.onPacket(0x0002, 104))
        assertEquals(1L, t.missed)
    }

    @Test fun duplicatesAreCountedNotAccepted() {
        val t = SequenceTracker()
        t.onPacket(5, 5)
        assertEquals(SequenceOutcome.DUPLICATE, t.onPacket(5, 5))
        assertEquals(1L, t.duplicates); assertEquals(1L, t.received)
    }

    @Test fun deviceRestartDetectedByUptime() {
        val t = SequenceTracker()
        t.onPacket(500, 500)
        assertEquals(SequenceOutcome.DEVICE_RESTART, t.onPacket(0, 1))
        assertEquals(1, t.restarts); assertEquals(0L, t.missed)
    }

    @Test fun hugeJumpIsResyncNotLoss() {
        val t = SequenceTracker()
        t.onPacket(100, 100)
        assertEquals(SequenceOutcome.RESYNC, t.onPacket(50, 101)) // backwards
        assertEquals(0L, t.missed)
    }

    @Test fun stalenessPolicy() {
        val p = StalenessPolicy(staleAfterMs = 3_500, lostAfterMs = 10_000)
        assertTrue(p.isStale(null, 0))
        assertFalse(p.isStale(1_000, 4_500))
        assertTrue(p.isStale(1_000, 4_501))
        assertFalse(p.isLost(null, 99_999)) // never received -> not "lost"
        assertTrue(p.isLost(0, 10_001))
    }

    @Test fun backoffGrowsAndCaps() {
        val b = ReconnectBackoff(baseMs = 1_000, maxMs = 30_000, jitterRatio = 0.0)
        val delays = List(8) { b.nextDelayMs() }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L), delays)
        b.reset()
        assertEquals(1_000L, b.nextDelayMs())
    }

    @Test fun backoffJitterStaysWithinBounds() {
        val b = ReconnectBackoff(baseMs = 1_000, maxMs = 30_000, jitterRatio = 0.2, random = Random(42))
        repeat(50) {
            val d = b.nextDelayMs()
            assertTrue("delay $d", d in 500..36_000)
        }
    }

    @Test fun reconnectPolicy() {
        assertTrue(ReconnectPolicy.shouldReconnect(DisconnectCause.LINK_LOST, true))
        assertTrue(ReconnectPolicy.shouldReconnect(DisconnectCause.CONNECT_FAILED, true))
        assertFalse(ReconnectPolicy.shouldReconnect(DisconnectCause.LINK_LOST, false))
        assertFalse(ReconnectPolicy.shouldReconnect(DisconnectCause.USER_REQUESTED, true))
        assertFalse(ReconnectPolicy.shouldReconnect(DisconnectCause.BLUETOOTH_OFF, true))
        assertFalse(ReconnectPolicy.shouldReconnect(DisconnectCause.SERVICE_NOT_FOUND, true))
    }
}
