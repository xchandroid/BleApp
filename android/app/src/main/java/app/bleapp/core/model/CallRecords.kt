package app.bleapp.core.model

import java.util.Locale
import java.util.UUID

enum class CallOutcome {
    COMPLETED,
    CANCELED,
    MISSED,
    REJECTED,
    DECLINED,
    NO_ANSWER,
    BUSY,
    INTERRUPTED,
}

object CallRecords {
    fun localId(callId: String): String = "call-$callId"

    fun label(outcome: CallOutcome, durationMs: Int = 0): String = when (outcome) {
        CallOutcome.COMPLETED -> "通话时长 ${formatDuration(durationMs)}"
        CallOutcome.CANCELED -> "已取消"
        CallOutcome.MISSED -> "未接来电"
        CallOutcome.REJECTED -> "已拒接"
        CallOutcome.DECLINED -> "对方已拒绝"
        CallOutcome.NO_ANSWER -> "对方未接听"
        CallOutcome.BUSY -> "对方正在通话中"
        CallOutcome.INTERRUPTED ->
            if (durationMs > 0) "通话中断 ${formatDuration(durationMs)}" else "呼叫中断"
    }

    fun formatDuration(durationMs: Int): String {
        val totalSec = ((durationMs.coerceAtLeast(0) + 999) / 1000).coerceAtLeast(1)
        val sec = totalSec % 60
        val min = (totalSec / 60) % 60
        val hour = totalSec / 3600
        return if (hour > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hour, min, sec)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", totalSec / 60, sec)
        }
    }

    fun connectedDurationMs(connectedAt: Long?, endedAt: Long): Int =
        connectedAt?.let {
            (endedAt - it).coerceIn(1000L, Int.MAX_VALUE.toLong()).toInt()
        } ?: 0

    fun isAlert(outcome: CallOutcome): Boolean =
        outcome == CallOutcome.MISSED || outcome == CallOutcome.NO_ANSWER

    fun buildMessage(
        callId: String = UUID.randomUUID().toString(),
        incoming: Boolean,
        outcome: CallOutcome,
        endedAt: Long = System.currentTimeMillis(),
        connectedAt: Long? = null,
        detail: String = "",
    ): ChatMessage = ChatMessage(
        localId = localId(callId),
        messageId = 0,
        direction = if (incoming) MessageDirection.INCOMING else MessageDirection.OUTGOING,
        text = detail,
        timestamp = endedAt,
        status = MessageStatus.DELIVERED,
        kind = MessageKind.CALL,
        callDurationMs = if (outcome == CallOutcome.COMPLETED || outcome == CallOutcome.INTERRUPTED) {
            connectedDurationMs(connectedAt, endedAt)
        } else {
            0
        },
        callOutcome = outcome,
    )

    fun appendIfAbsent(messages: List<ChatMessage>, message: ChatMessage, maxHistory: Int): List<ChatMessage> {
        if (messages.any { it.localId == message.localId }) return messages
        return (messages + message).takeLast(maxHistory)
    }
}
