package com.minimart.pos.util

/**
 * A hand-made correction: the owner reverses a posted entry and says why. The original stays exactly as it was; the
 * reversal is a new entry with every debit and credit swapped, dated today (so a closed month never changes).
 *
 * Only entries that come from a free-standing record can be reversed here. A sale, delivery, payment or loss is corrected
 * where it was made (refund, void, adjust), and the ledger follows; reversing it here would leave the books disagreeing with the record.
 */
object ManualReversal {
    private val ALLOWED = setOf(JournalBuilder.EXPENSE, JournalBuilder.MPESA_SETTLEMENT)

    /** Why this entry cannot be reversed right now, or null when it can. */
    fun refusal(sourceType: String, reversesId: Long, alreadyReversed: Boolean, reason: String): String? = when {
        reason.isBlank() -> "Say why you are reversing this entry."
        reversesId != 0L || sourceType == JournalBuilder.SALE_REVERSAL || sourceType == JournalBuilder.MANUAL_REVERSAL -> "This entry is already a reversal."
        alreadyReversed -> "This entry has already been reversed."
        sourceType !in ALLOWED -> "This entry comes from a record in the app (a sale, delivery, payment or loss). Correct it there, with a refund, void or adjustment, and the books follow."
        else -> null
    }

    fun draft(entryId: Long, memo: String, lines: List<PostingLine>, at: Long, reason: String): JournalDraft =
        JournalDraft(JournalBuilder.EXPENSE, entryId, at, memo, lines)
            .reversed(JournalBuilder.MANUAL_REVERSAL, at, "Reversal of #$entryId ($memo): ${reason.trim().take(200)}")
}
