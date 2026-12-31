package app.bleapp.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRecordsTest {

    @Test
    fun labelsCoverAllOutcomes() {
        assertEquals("通话时长 01:05", CallRecords.label(CallOutcome.COMPLETED, 65_000))
        assertEquals("已取消", CallRecords.label(CallOutcome.CANCELED))
        assertEquals("未接来电", CallRecords.label(CallOutcome.MISSED))
        assertEquals("已拒接", CallRecords.label(CallOutcome.REJECTED))
        assertEquals("对方已拒绝", CallRecords.label(CallOutcome.DECLINED))
        assertEquals("对方未接听", CallRecords.label(CallOutcome.NO_ANSWER))
        assertEquals("对方正在通话中", CallRecords.label(CallOutcome.BUSY))
        assertEquals("通话中断 00:30", CallRecords.label(CallOutcome.INTERRUPTED, 30_000))
        assertEquals("呼叫中断", CallRecords.label(CallOutcome.INTERRUPTED, 0))
    }

    @Test
    fun durationFormatsMinutesAndHours() {
        assertEquals("00:01", CallRecords.formatDuration(1))
        assertEquals("01:00", CallRecords.formatDuration(60_000))
        assertEquals("09:59", CallRecords.formatDuration(599_000))
        assertEquals("10:00", CallRecords.formatDuration(600_000))
        assertEquals("1:01:01", CallRecords.formatDuration(3_661_000))
    }

    @Test
    fun connectedDurationUsesConnectedTimestamp() {
        assertEquals(0, CallRecords.connectedDurationMs(null, 10_000L))
        assertEquals(3_500, CallRecords.connectedDurationMs(6_500L, 10_000L))
        assertEquals(1_000, CallRecords.connectedDurationMs(10_000L, 10_200L))
    }

    @Test
    fun buildMessageSetsDirectionDurationAndStatus() {
        val missed = CallRecords.buildMessage(
            callId = "abc",
            incoming = true,
            outcome = CallOutcome.MISSED,
            endedAt = 20_000L,
            detail = "对方已取消",
        )
        assertEquals("call-abc", missed.localId)
        assertEquals(MessageDirection.INCOMING, missed.direction)
        assertEquals(MessageKind.CALL, missed.kind)
        assertEquals(MessageStatus.DELIVERED, missed.status)
        assertEquals(0, missed.callDurationMs)
        assertEquals("对方已取消", missed.text)

        val done = CallRecords.buildMessage(
            callId = "def",
            incoming = false,
            outcome = CallOutcome.COMPLETED,
            endedAt = 90_000L,
            connectedAt = 25_000L,
        )
        assertEquals(MessageDirection.OUTGOING, done.direction)
        assertEquals(65_000, done.callDurationMs)
        assertTrue(CallRecords.isAlert(CallOutcome.MISSED))
        assertTrue(CallRecords.isAlert(CallOutcome.NO_ANSWER))
        assertFalse(CallRecords.isAlert(CallOutcome.COMPLETED))
    }

    @Test
    fun appendIfAbsentDeduplicatesAndTrimsHistory() {
        val m1 = CallRecords.buildMessage(callId = "1", incoming = false, outcome = CallOutcome.CANCELED)
        val m2 = CallRecords.buildMessage(callId = "2", incoming = true, outcome = CallOutcome.MISSED)
        val list = CallRecords.appendIfAbsent(listOf(m1), m2, maxHistory = 2)
        assertEquals(listOf(m1, m2), list)
        assertEquals(list, CallRecords.appendIfAbsent(list, m2, maxHistory = 2))
        val m3 = CallRecords.buildMessage(callId = "3", incoming = false, outcome = CallOutcome.COMPLETED)
        assertEquals(listOf(m2, m3), CallRecords.appendIfAbsent(list, m3, maxHistory = 2))
    }
}
