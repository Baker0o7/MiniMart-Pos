package com.minimart.pos.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopAssistantTest {
    private val facts = ShopFacts(listOf("Sales this week: 1,250,000 (KES 12,500.00)", "Best seller: Sugar 1kg, 84 sold", "Low stock: Milk 500ml (3 left)"))

    @Test fun `an answer built only from the facts passes`() {
        val v = AnswerGuard.check("Sugar 1kg sold best with 84 sold. Sales were KES 12,500.00 this week.", facts)
        assertTrue(v is AnswerGuard.Verdict.Ok)
    }

    @Test fun `a number the app never supplied is rejected`() {
        val v = AnswerGuard.check("You sold 90 sugar and made 12,500.00.", facts) as AnswerGuard.Verdict.Rejected
        assertEquals(listOf("90"), v.stray)
    }

    @Test fun `a sum the model did itself is rejected`() {
        val v = AnswerGuard.check("Sugar plus milk is 87 items.", facts)
        assertTrue(v is AnswerGuard.Verdict.Rejected)
    }

    @Test fun `commas and trailing zeros do not matter`() {
        assertTrue(AnswerGuard.check("Sales were 12500.0 shillings, or 1250000 cents.", facts) is AnswerGuard.Verdict.Ok)
    }

    @Test fun `numbers the owner typed may be repeated`() {
        assertTrue(AnswerGuard.check("Over the last 7 days: sugar sold 84.", facts, "show the last 7 days") is AnswerGuard.Verdict.Ok)
    }

    @Test fun `an empty answer is rejected`() = assertTrue(AnswerGuard.check("   ", facts) is AnswerGuard.Verdict.Rejected)

    @Test fun `an answer with no numbers at all passes`() = assertTrue(AnswerGuard.check("I do not have that information.", facts) is AnswerGuard.Verdict.Ok)

    @Test fun `plain answer is the facts and never invents`() {
        assertEquals(facts.lines.joinToString("\n"), AnswerGuard.plainAnswer(facts))
        assertEquals("There is nothing recorded yet to answer that.", AnswerGuard.plainAnswer(ShopFacts(emptyList())))
    }

    @Test fun `facts are cut on a line boundary`() {
        val big = ShopFacts((1..500).map { "Line number $it with some padding text" })
        val t = big.asText(1_000)
        assertTrue(t.length <= 1_000)
        assertTrue(t.lines().all { it.startsWith("Line number ") && it.endsWith("padding text") })
    }

    @Test fun `prompt carries the rules the facts and the question`() {
        val p = AssistantPrompt.build("  what sold best?  ", facts, "2026-12-12")
        assertTrue(p.contains("ONLY from the facts"))
        assertTrue(p.contains("Best seller: Sugar 1kg"))
        assertTrue(p.endsWith("Question: what sold best?"))
    }

    @Test fun `a small phone is told so and an adequate one is not`() {
        assertTrue(AssistantReadiness.problem(2_000, 800, 4_000)!!.contains("too little memory"))
        assertEquals("No assistant model has been added yet.", AssistantReadiness.problem(6_000, 0, 4_000))
        assertTrue(AssistantReadiness.problem(6_000, 800, 100)!!.contains("space"))
        assertNull(AssistantReadiness.problem(6_000, 800, 4_000))
    }

    private val picked = ShopFacts(listOf(
        "Sales today: 3 sales, takings KES 900", "Gross profit today: KES 200", "Expenses today: KES 50",
        "Sales in the last 7 days: 20 sales, takings KES 6,000", "Gross profit in the last 7 days: KES 1,500",
        "Best sellers in the last 30 days: Milk (40 sold)", "Running low on stock: Sugar (2 left)"))

    @Test fun `a profit question this week shows only the weekly profit line`() {
        assertEquals(listOf("Gross profit in the last 7 days: KES 1,500"), FactPicker.relevant("What is my profit this week?", picked))
    }

    @Test fun `a stock question shows the low stock line`() {
        assertEquals(listOf("Running low on stock: Sugar (2 left)"), FactPicker.relevant("what is running low?", picked))
    }

    @Test fun `a question that matches nothing falls back to the first lines`() {
        assertEquals(picked.lines.take(3), FactPicker.relevant("hello there", picked, 3))
    }

    @Test fun `relevant facts go first and nothing is lost`() {
        val p = FactPicker.prioritise("any expenses today", picked)
        assertEquals("Expenses today: KES 50", p.lines.first())
        assertEquals(picked.lines.toSet(), p.lines.toSet())
        assertEquals(picked.lines.size, p.lines.size)
    }

    @Test fun `plain answer follows the question`() {
        assertEquals("Expenses today: KES 50", AnswerGuard.plainAnswer(picked, question = "How much did I spend today?"))
    }

    @Test fun `answer rows split label and value`() {
        val r = AnswerFormat.rows("Sales today: 3 sales, takings KES 900\nRunning low on stock: Sugar (2 left)\nNothing here")
        assertEquals(AnswerRow("Sales today", "3 sales, takings KES 900"), r[0])
        assertEquals(AnswerRow("Running low on stock", "Sugar (2 left)"), r[1])
        assertEquals(AnswerRow("Nothing here", ""), r[2])
    }

    @Test fun `next questions skip the ones already asked`() {
        val n = AnswerFormat.nextQuestions(listOf("How much did I sell today?"), 2)
        assertEquals(2, n.size)
        assertTrue(n.none { it.first == "How much did I sell today?" })
    }

    private val wide = ShopFacts(picked.lines + listOf(
        "Customers owe you: KES 4,000", "You owe suppliers: KES 9,000",
        "Biggest expenses in the last 30 days: Rent KES 5,000",
        "Expected takings over the next 14 days: KES 40,000",
        "Branch Mombasa in the last 7 days: takings KES 8,000, profit after expenses KES 1,000"))

    @Test fun `debt questions find what is owed`() {
        assertEquals(listOf("Customers owe you: KES 4,000", "You owe suppliers: KES 9,000"), FactPicker.relevant("who owes me money?", wide))
    }

    @Test fun `forecast and branch questions find their lines`() {
        assertEquals(listOf("Expected takings over the next 14 days: KES 40,000"), FactPicker.relevant("what should I expect over the next 2 weeks?", wide))
        assertEquals(1, FactPicker.relevant("how are my branches doing", wide).size)
    }

    @Test fun `an expense question also finds the biggest expenses`() {
        val r = FactPicker.relevant("what did I spend this month?", wide)
        assertTrue(r.any { it.startsWith("Biggest expenses") })
    }

    private val days = ShopFacts(listOf(
        "Gross profit today: KES 200", "Gross profit yesterday: KES 300", "Gross profit in the last 7 days: KES 1,500",
        "Sales yesterday: 4 sales, takings KES 1,000"))

    @Test fun `a follow-up keeps the topic of the question before it`() {
        val q = FactPicker.withContext("and yesterday?", "What is my profit this week?")
        assertEquals(listOf("Gross profit yesterday: KES 300"), FactPicker.relevant(q, days))
    }

    @Test fun `a question with its own topic is left alone`() {
        assertEquals("how much did I sell today?", FactPicker.withContext("how much did I sell today?", "profit this week"))
        assertEquals("hello", FactPicker.withContext("hello", "profit this week"))
        assertEquals("anything", FactPicker.withContext("anything", null))
    }

    @Test fun `products are found by name`() {
        val names = listOf("Milk", "Milk Powder", "Sugar", "Rice", "Ox")
        assertEquals(listOf("Milk Powder"), ProductMatch.find("how much milk powder is left?", names))
        assertEquals(listOf("Milk"), ProductMatch.find("how many MILK sold", names))
        assertEquals(listOf("Sugar"), ProductMatch.find("do I have sugars", names))
        assertTrue(ProductMatch.find("how are things", names).isEmpty())
    }

    @Test fun `product lines lead the answer`() {
        val line = "Product Milk: 12 in stock, 40 sold in the last 30 days (9 in the last 7 days), price KES 60"
        val f = ShopFacts(picked.lines + line)
        assertEquals(listOf(line), FactPicker.relevant("how much milk do I have?", f))
        assertEquals(line, FactPicker.prioritise("milk", f).lines.first())
    }

    @Test fun `low memory mode and the free-memory check`() {
        assertTrue(AssistantMemory.isLowMemory(4_000, 3_000))
        assertTrue(AssistantMemory.isLowMemory(8_000, 1_000))
        assertTrue(!AssistantMemory.isLowMemory(6_000, 2_500))
        assertEquals(1_500L, AssistantMemory.neededMb(800))
        assertNull(AssistantMemory.problem(2_000, 800))
        assertTrue(AssistantMemory.problem(1_000, 800)!!.contains("Close other apps"))
        assertNull(AssistantMemory.problem(10, 0))
        val many = ShopFacts((1..20).map { "Fact $it: $it" })
        assertEquals(8, AssistantMemory.trim(many, true).lines.size)
        assertEquals("Fact 1: 1", AssistantMemory.trim(many, true).lines.first())
        assertEquals(20, AssistantMemory.trim(many, false).lines.size)
        assertNull(AssistantMemory.peakNote(0))
        assertEquals("This answer used up to 910 MB of memory.", AssistantMemory.peakNote(910))
    }

    @Test fun `questions about losing money find the loss and margin facts`() {
        val facts = ShopFacts(listOf("Sales today: 3 sales, takings KES 900.00", "Best sellers today: Milk (3 sold)",
            "Stock written off (expired, damaged) in the last 30 days: KES 150.00", "Margin warnings: Milk (sells below cost); Sugar (thin margin)"))
        val picked = FactPicker.prioritise("Am I losing money on anything?", facts).lines
        assertTrue(picked.take(2).all { it.startsWith("Stock written off") || it.startsWith("Margin warnings") })
        assertTrue(FactPicker.prioritise("how much was damaged or expired?", facts).lines.first().startsWith("Stock written off"))
    }
}
