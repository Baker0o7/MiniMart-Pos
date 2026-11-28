package com.minimart.pos.data

import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.entity.StockMovement
import com.minimart.pos.data.repository.StockInsightsRepository
import com.minimart.pos.data.repository.tagStock
import com.minimart.pos.util.ReconStatus
import com.minimart.pos.util.StockFlag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StockInsightsRepositoryTest : DbTestBase() {
    private fun repo() = StockInsightsRepository(db)
    private fun product(name: String, stock: Int, cost: Double = 10.0, added: Long = System.currentTimeMillis()) = runBlocking {
        db.productDao().insertProduct(Product(barcode = "b-$name-${System.nanoTime()}", name = name, price = 20.0, costPrice = cost, stock = stock, createdAt = added))
    }

    @Test fun anUntaggedStockChangeShowsAsUnexplained() = runBlocking {
        val id = product("Soda", 10)
        db.tagStock(StockMovement.Reasons.RECEIVE, 1) { db.productDao().incrementStock(id, 5) }
        db.productDao().decrementStock(id, 4)          // nobody said why
        val r = repo().reconcile().single { it.productId == id }
        assertEquals(ReconStatus.UNEXPLAINED, r.status)
        assertEquals(-4.0, r.unexplained, 1e-9)
        assertEquals(5.0, r.byReason.getValue(StockMovement.Reasons.RECEIVE), 1e-9)
    }

    @Test fun aProductWithOnlyTaggedChangesIsOk() = runBlocking {
        val id = product("Milk", 10)
        db.tagStock(StockMovement.Reasons.RECEIVE, 1) { db.productDao().incrementStock(id, 5) }
        assertEquals(ReconStatus.OK, repo().reconcile().single { it.productId == id }.status)
    }

    @Test fun anOldProductThatNeverSoldIsDeadStock() = runBlocking {
        val old = System.currentTimeMillis() - 200L * 24 * 60 * 60 * 1000
        val id = product("Dusty", 10, added = old)
        val i = repo().intelligence().single { it.facts.productId == id }
        assertTrue(StockFlag.DEAD in i.flags)
        assertEquals(10000L, i.stockValue.cents)
    }

    @Test fun noPriceHistoryWithoutDeliveries() = runBlocking {
        assertTrue(repo().pricePoints().isEmpty())
    }
}
