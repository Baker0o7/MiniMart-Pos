package com.minimart.pos.util

/**
 * The part of the on-device shop assistant that does not depend on any AI library.
 *
 * The rule: the APP works out every number (from the books, in cents); the language model only phrases an answer from the
 * facts it is given. A small model that is allowed to do its own sums or recall will eventually state a wrong total, so
 * [AnswerGuard] throws away any answer that contains a number the app did not supply.
 */
data class ShopFacts(val lines: List<String>) {
    /** Facts as the model sees them, cut to [maxChars] on a line boundary so a small model's context is never overrun. */
    fun asText(maxChars: Int = 3_000): String {
        val out = StringBuilder()
        for (l in lines) {
            if (out.length + l.length + 1 > maxChars) break
            out.append(l).append('\n')
        }
        return out.toString().trimEnd()
    }
}

object AssistantPrompt {
    fun build(question: String, facts: ShopFacts, today: String): String = buildString {
        appendLine("You help a small shop owner understand their shop. Today is $today.")
        appendLine("Answer ONLY from the facts below. Copy numbers exactly as written; never add, subtract, round or estimate numbers yourself.")
        appendLine("If the facts do not contain the answer, say you do not have that information. Reply in at most three short sentences, in plain words.")
        appendLine()
        appendLine("Facts:")
        appendLine(facts.asText())
        appendLine()
        append("Question: ").append(question.trim().take(300))
    }
}

object AnswerGuard {
    sealed class Verdict {
        data class Ok(val text: String) : Verdict()
        /** The model quoted numbers the app never gave it. [stray] lists them. */
        data class Rejected(val stray: List<String>) : Verdict()
    }

    private val number = Regex("""\d[\d,]*(?:\.\d+)?""")

    private fun normalise(token: String) = token.replace(",", "").trimEnd('.').let { if (it.contains('.')) it.trimEnd('0').trimEnd('.') else it }

    fun numbersIn(text: String): Set<String> = number.findAll(text).map { normalise(it.value) }.filter { it.isNotEmpty() }.toSet()

    /** Every number in [answer] must also appear in [facts] or in the owner's own [question]. */
    fun check(answer: String, facts: ShopFacts, question: String = ""): Verdict {
        val clean = answer.trim()
        if (clean.isEmpty()) return Verdict.Rejected(emptyList())
        val allowed = numbersIn(facts.asText(Int.MAX_VALUE)) + numbersIn(question)
        val stray = numbersIn(clean).filter { it !in allowed }
        return if (stray.isEmpty()) Verdict.Ok(clean) else Verdict.Rejected(stray.sorted())
    }

    /** What to show when the model is unavailable or its answer was rejected: the facts themselves, never a guess. */
    fun plainAnswer(facts: ShopFacts, limit: Int = 8): String =
        if (facts.lines.isEmpty()) "There is nothing recorded yet to answer that."
        else facts.lines.take(limit).joinToString("\n")
}

/** Whether a phone can be asked to run a language model at all. Below the floor the app should not even try. */
object AssistantReadiness {
    const val MIN_TOTAL_RAM_MB = 3_500L
    const val MIN_FREE_MB_FOR_MODEL = 512L

    fun problem(totalRamMb: Long, modelFileMb: Long, freeStorageMb: Long): String? = when {
        totalRamMb < MIN_TOTAL_RAM_MB ->
            "This phone has too little memory ($totalRamMb MB) to run the assistant. The rest of the app is not affected."
        modelFileMb <= 0 -> "No assistant model has been added yet."
        freeStorageMb < MIN_FREE_MB_FOR_MODEL -> "Free up some space on this phone first."
        else -> null
    }
}
