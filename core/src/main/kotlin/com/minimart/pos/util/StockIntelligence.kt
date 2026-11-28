package com.minimart.pos.util

/** What the dashboard knows about one product. Quantities are in the product's own measure (units or kilograms). */
data class StockFacts(
    val productId: Long, val name: String, val category: String,
    val stock: Double, val unitCost: Double, val price: Double,
    val sold30: Double, val sold90: Double,
    /** Epoch ms of the last sale; 0 = never sold. */
    val lastSoldAt: Long,
    /** When the product was added; a new product is not "dead" yet. */
    val addedAt: Long,
    val lowStockThreshold: Double, val minOrderQty: Int,
    val expiredQty: Double = 0.0, val expiringSoonQty: Double = 0.0
)

enum class StockRisk { HIGH, MEDIUM, LOW }
enum class StockFlag { OUT_WITH_DEMAND, LOW, DEAD, SLOW, OVERSTOCK, EXPIRED, EXPIRING }

data class StockInsight(
    val facts: StockFacts,
    val stockValue: Money,
    /** Average units sold per day, leaning on the last 30 days and falling back to 90. */
    val dailyRate: Double,
    val daysCover: Double?,
    val daysSinceSale: Int?,
    val flags: List<StockFlag>,
    val risk: StockRisk,
    val reorderQty: Int,
    val reorderValue: Money,
    /** Sales per day lost while out of stock, at the selling price. */
    val dailySalesAtRisk: Money
)

data class IntelligenceSummary(
    val products: Int,
    val stockValue: Money,
    val deadValue: Money, val deadCount: Int,
    val slowValue: Money, val slowCount: Int,
    val overstockValue: Money,
    val expiredValue: Money, val expiringValue: Money,
    val reorderValue: Money, val reorderCount: Int,
    val outWithDemand: Int, val dailySalesAtRisk: Money,
    /** How many times the stock was sold through in a year, at cost; null with no stock or no sales. */
    val turnover: Double?,
    /** Days the stock on hand would last at the recent sales pace; null with no sales. */
    val daysOfInventory: Double?
)

/** Rules behind the Stock Intelligence dashboard: risk, dead stock, turnover and what to reorder, tested without a phone. */
object StockIntelligence {
    const val DEAD_DAYS = 60
    const val SLOW_COVER_DAYS = 120.0
    const val OVERSTOCK_COVER_DAYS = 180.0
    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun analyse(f: StockFacts, now: Long): StockInsight {
        val rate = when {
            f.sold30 > 0.0 -> f.sold30 / 30.0
            f.sold90 > 0.0 -> f.sold90 / 90.0
            else -> 0.0
        }
        val stock = f.stock.coerceAtLeast(0.0)
        val cover = if (rate > 0.0) stock / rate else null
        val sinceSale = if (f.lastSoldAt > 0L) ((now - f.lastSoldAt) / DAY_MS).toInt().coerceAtLeast(0) else null
        val ageDays = ((now - f.addedAt) / DAY_MS).toInt()
        val value = Money.fromDouble(stock * f.unitCost)

        val flags = mutableListOf<StockFlag>()
        if (stock <= 0.0 && rate > 0.0) flags += StockFlag.OUT_WITH_DEMAND
        val plan = RestockPlanner.plan(stock, f.sold90.coerceAtLeast(f.sold30), if (f.sold30 > 0.0 && f.sold90 <= f.sold30) 30 else 90, f.lowStockThreshold, f.minOrderQty)
        if (plan.needsReorder && stock > 0.0) flags += StockFlag.LOW
        val dead = stock > 0.0 && ageDays >= DEAD_DAYS && (sinceSale == null || sinceSale >= DEAD_DAYS)
        if (dead) flags += StockFlag.DEAD
        else if (cover != null && cover >= OVERSTOCK_COVER_DAYS) flags += StockFlag.OVERSTOCK
        else if (cover != null && cover >= SLOW_COVER_DAYS) flags += StockFlag.SLOW
        if (f.expiredQty > 0.0) flags += StockFlag.EXPIRED
        else if (f.expiringSoonQty > 0.0) flags += StockFlag.EXPIRING

        val risk = when {
            StockFlag.EXPIRED in flags || StockFlag.OUT_WITH_DEMAND in flags -> StockRisk.HIGH
            StockFlag.LOW in flags || StockFlag.DEAD in flags || StockFlag.EXPIRING in flags || StockFlag.OVERSTOCK in flags -> StockRisk.MEDIUM
            else -> StockRisk.LOW
        }
        val reorderQty = if (plan.needsReorder) plan.suggestedQty else 0
        return StockInsight(
            facts = f, stockValue = value, dailyRate = rate, daysCover = cover, daysSinceSale = sinceSale,
            flags = flags, risk = risk, reorderQty = reorderQty,
            reorderValue = Money.fromDouble(reorderQty * f.unitCost),
            dailySalesAtRisk = if (StockFlag.OUT_WITH_DEMAND in flags) Money.fromDouble(rate * f.price) else Money.ZERO
        )
    }

    fun analyseAll(facts: List<StockFacts>, now: Long): List<StockInsight> = facts.map { analyse(it, now) }

    fun summarize(list: List<StockInsight>): IntelligenceSummary {
        fun value(flag: StockFlag) = list.filter { flag in it.flags }.map { it.stockValue }.sum()
        val stockValue = list.map { it.stockValue }.sum()
        val cogsYear = list.sumOf { it.facts.sold90 * it.facts.unitCost } * (365.0 / 90.0)
        val dailyCogs = list.sumOf { it.dailyRate * it.facts.unitCost }
        return IntelligenceSummary(
            products = list.size, stockValue = stockValue,
            deadValue = value(StockFlag.DEAD), deadCount = list.count { StockFlag.DEAD in it.flags },
            slowValue = value(StockFlag.SLOW), slowCount = list.count { StockFlag.SLOW in it.flags },
            overstockValue = value(StockFlag.OVERSTOCK),
            expiredValue = list.filter { StockFlag.EXPIRED in it.flags }.map { Money.fromDouble(it.facts.expiredQty * it.facts.unitCost) }.sum(),
            expiringValue = list.filter { StockFlag.EXPIRING in it.flags }.map { Money.fromDouble(it.facts.expiringSoonQty * it.facts.unitCost) }.sum(),
            reorderValue = list.map { it.reorderValue }.sum(), reorderCount = list.count { it.reorderQty > 0 },
            outWithDemand = list.count { StockFlag.OUT_WITH_DEMAND in it.flags },
            dailySalesAtRisk = list.map { it.dailySalesAtRisk }.sum(),
            turnover = if (stockValue.cents > 0 && cogsYear > 0) cogsYear / stockValue.toDouble() else null,
            daysOfInventory = if (dailyCogs > 0 && stockValue.cents > 0) stockValue.toDouble() / dailyCogs else null
        )
    }

    /** Dead stock with the most money tied up first. */
    fun deadStock(list: List<StockInsight>) = list.filter { StockFlag.DEAD in it.flags }.sortedByDescending { it.stockValue.cents }

    /** What to reorder, biggest order value first. */
    fun reorderList(list: List<StockInsight>) = list.filter { it.reorderQty > 0 }.sortedByDescending { it.reorderValue.cents }

    /** Riskiest first, then by the money involved. */
    fun atRisk(list: List<StockInsight>) = list.filter { it.risk != StockRisk.LOW }
        .sortedWith(compareBy<StockInsight> { it.risk.ordinal }.thenByDescending { it.stockValue.cents })
}
