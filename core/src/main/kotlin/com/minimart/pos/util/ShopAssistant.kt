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

/**
 * Picks the facts that answer THIS question. A small model reads better when the relevant lines come first, and when no
 * model is available the owner should see only the lines they asked about, not the first eight lines of everything.
 */
object FactPicker {
    private val topicWords = mapOf(
        "sales" to listOf("sale", "sold", "i sell", "we sell", "takings", "revenue", "income", "turnover", "مبيعات", "بعت", "إيراد", "دخل"),
        "profit" to listOf("profit", "margin", "earn", "ربح", "أرباح"),
        "loss" to listOf("loss", "losing", "waste", "wastage", "expired", "damaged", "written off", "below cost", "خسارة", "تالف", "منتهي"),
        "expenses" to listOf("expense", "spent", "spend", "cost", "مصروف", "مصاريف", "أنفقت"),
        "best" to listOf("best", "top", "most", "popular", "selling", "الأكثر", "أفضل"),
        "stock" to listOf("stock", "low", "running out", "reorder", "restock", "left", "مخزون", "ينفد", "النفاد", "منخفض"),
        "owed" to listOf("owe", "debt", "unpaid", "credit", "supplier", "دين", "ديون", "مدين", "يدين", "مورد"),
        "forecast" to listOf("forecast", "expect", "predict", "next 14", "next two", "coming", "tomorrow", "توقع", "القادم"),
        "branch" to listOf("branch", "branches", "other shop", "فرع", "الفروع")
    )
    private val topicPrefix = mapOf(
        "sales" to listOf("Sales "), "profit" to listOf("Gross profit ", "Margin warnings"), "loss" to listOf("Stock written off", "Margin warnings"), "expenses" to listOf("Expenses ", "Biggest expenses"),
        "best" to listOf("Best sellers "), "stock" to listOf("Running low"), "owed" to listOf("Customers owe", "You owe suppliers"),
        "forecast" to listOf("Expected "), "branch" to listOf("Branch ")
    )
    private val periodWords = mapOf(
        "today" to listOf("today", "اليوم"),
        "yesterday" to listOf("yesterday", "أمس", "امس"),
        "the last 7 days" to listOf("week", "7 day", "الأسبوع", "اسبوع"),
        "the last 30 days" to listOf("month", "30 day", "الشهر")
    )

    private val followUpStarts = listOf("and ", "what about", "how about", "و")

    /**
     * Follow-ups like "and yesterday?" carry no topic of their own. When the new question names a period but no topic,
     * the previous question's topic is kept and its period dropped, so "profit this week" then "and yesterday?" asks about
     * yesterday's profit. Anything else is left exactly as typed.
     */
    fun withContext(question: String, previous: String?): String {
        if (previous.isNullOrBlank()) return question
        val q = question.lowercase().trim()
        val hasTopic = topicWords.values.any { w -> w.any { q.contains(it) } }
        val hasPeriod = periodWords.values.any { w -> w.any { q.contains(it) } }
        val followUp = hasPeriod || q.startsWith("and ") || q.contains("what about") || q.contains("how about") || q.startsWith("و")
        if (hasTopic || !followUp) return question
        var kept = previous.lowercase()
        if (hasPeriod) periodWords.values.flatten().forEach { kept = kept.replace(it, " ") }
        return "$kept $question"
    }

    /** The lines that answer [question], best match first; the first [limit] lines when the question matches no topic. */
    fun relevant(question: String, facts: ShopFacts, limit: Int = 8): List<String> {
        val q = question.lowercase()
        val product = facts.lines.filter { it.startsWith("Product ") }
        if (product.isNotEmpty()) {
            val topical = topicWords.values.any { w -> w.any { q.contains(it) } }
            val rest = if (topical) relevantTopics(q, facts, limit).filter { !it.startsWith("Product ") } else emptyList()
            return (product + rest).take(limit)
        }
        return relevantTopics(q, facts, limit)
    }

    private fun relevantTopics(q: String, facts: ShopFacts, limit: Int): List<String> {
        val topics = topicWords.filter { (_, w) -> w.any { q.contains(it) } }.keys
        val onTopic = facts.lines.filter { l -> topics.any { topicPrefix.getValue(it).any { p -> l.startsWith(p) } } }
        if (onTopic.isEmpty()) return facts.lines.take(limit)
        val periods = periodWords.filter { (_, w) -> w.any { q.contains(it) } }.keys
        val onPeriod = if (periods.isEmpty()) onTopic else onTopic.filter { l -> periods.any { l.contains(it) } }
        return onPeriod.ifEmpty { onTopic }.take(limit)
    }

    /** All facts, with the relevant ones first so a context cut never drops them. */
    fun prioritise(question: String, facts: ShopFacts): ShopFacts {
        val first = relevant(question, facts, Int.MAX_VALUE).let { if (it.size == facts.lines.size) emptyList() else it }
        return ShopFacts(first + facts.lines.filter { it !in first })
    }
}

/** One row of a plain-facts answer: "Sales today" / "3 sales, takings KES 900". */
data class AnswerRow(val label: String, val value: String)

object AnswerFormat {
    /** Splits fact lines at the first ": " so the screen can show a label and a value instead of a wall of text. A line without one is all label. */
    fun rows(text: String): List<AnswerRow> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { l ->
        val i = l.indexOf(": ")
        if (i in 1 until l.length - 2) AnswerRow(l.substring(0, i), l.substring(i + 2)) else AnswerRow(l, "")
    }

    /** Questions worth offering next: the suggestions not asked yet, in order, at most [max]. */
    fun nextQuestions(asked: Collection<String>, max: Int = 3): List<Pair<String, String>> {
        val done = asked.map { it.trim().lowercase() }.toSet()
        return AssistantSuggestions.all.filter { it.first.lowercase() !in done && it.second.lowercase() !in done }.take(max)
    }
}

/** Finds which products a question is about, by name, so the app can look up exactly those. */
object ProductMatch {
    /** Up to [max] names found in [question] (case and a trailing "s" ignored); a name inside a longer matched name is skipped. */
    fun find(question: String, names: Collection<String>, max: Int = 3): List<String> {
        val q = question.lowercase()
        val hits = names.distinct().filter { n ->
            val l = n.lowercase().trim()
            l.length >= 3 && (q.contains(l) || (l.length >= 4 && l.endsWith("s") && q.contains(l.dropLast(1))))
        }.sortedByDescending { it.length }
        val out = ArrayList<String>()
        for (n in hits) if (out.none { it.lowercase().contains(n.lowercase()) }) out += n
        return out.take(max)
    }
}

/** Questions the owner can tap instead of typing. Each one is answerable from the facts the app gathers. */
object AssistantSuggestions {
    val all: List<Pair<String, String>> = listOf(
        "How much did I sell today?" to "كم بعت اليوم؟",
        "Who owes me money?" to "من يدينني بالمال؟",
        "What should I expect over the next 2 weeks?" to "ماذا أتوقع في الأسبوعين القادمين؟",
        "What is my profit this week?" to "كم ربحي هذا الأسبوع؟",
        "What are my best sellers this month?" to "ما الأكثر مبيعاً هذا الشهر؟",
        "What is running low on stock?" to "ما الذي على وشك النفاد؟",
        "What did I spend this month?" to "كم أنفقت هذا الشهر؟",
        "Am I losing money on anything?" to "هل أخسر المال في شيء ما؟"
    )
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
    fun plainAnswer(facts: ShopFacts, limit: Int = 8, question: String = ""): String =
        if (facts.lines.isEmpty()) "There is nothing recorded yet to answer that."
        else FactPicker.relevant(question, facts, limit).joinToString("\n")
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

/**
 * Memory rules for the on-device model. The model file is memory-mapped and then needs working space on top, so before
 * loading it we check how much RAM is really free (not just how much the phone has) and, on small or busy phones, send
 * a shorter prompt so the answer needs less memory. The app's own numbers never depend on any of this.
 */
object AssistantMemory {
    const val LOW_TOTAL_RAM_MB = 4_096L
    const val LOW_AVAILABLE_MB = 1_500L
    const val LOW_MODE_FACT_LINES = 8

    fun isLowMemory(totalRamMb: Long, availableMb: Long): Boolean = totalRamMb <= LOW_TOTAL_RAM_MB || availableMb < LOW_AVAILABLE_MB

    /** Free memory the model needs before it is loaded: the file itself plus working space. */
    fun neededMb(modelFileMb: Long): Long = modelFileMb * 3 / 2 + 300

    /** A plain-language reason not to load the model right now, or null when there is room. */
    fun problem(availableMb: Long, modelFileMb: Long): String? =
        if (modelFileMb > 0 && availableMb < neededMb(modelFileMb))
            "There is not enough free memory right now ($availableMb MB free, about ${neededMb(modelFileMb)} MB needed). Close other apps and ask again. Your facts are shown below."
        else null

    /** In low-memory mode only the most relevant facts go to the model; everything is still checked against all of them. */
    fun trim(facts: ShopFacts, lowMemory: Boolean): ShopFacts = if (lowMemory && facts.lines.size > LOW_MODE_FACT_LINES) ShopFacts(facts.lines.take(LOW_MODE_FACT_LINES)) else facts

    fun peakNote(peakMb: Long): String? = if (peakMb > 0) "This answer used up to $peakMb MB of memory." else null
}
