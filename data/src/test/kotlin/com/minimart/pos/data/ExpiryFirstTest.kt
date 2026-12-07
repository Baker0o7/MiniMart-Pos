package com.minimart.pos.data

import com.minimart.pos.data.entity.Product
import com.minimart.pos.data.repository.BatchRepository
import com.minimart.pos.util.ExpiryStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExpiryFirstTest : DbTestBase() {
    private val day = 24L * 60 * 60 * 1000
    private val now = System.currentTimeMillis()
    private fun repo() = BatchRepository(db.batchDao(), db.productDao())
    private fun product() = runBlocking { db.productDao().insertProduct(Product(barcode = "b-${System.nanoTime()}", name = "Yoghurt", price = 20.0, stock = 30)) }

    @Test fun theBatchThatExpiresFirstIsSoldFirstEvenIfItArrivedLater() = runBlocking {
        val id = product()
        repo().addBatch(id, 10.0, 5.0, "TEST", "OLDER-LONG", now + 60 * day)
        Thread.sleep(5)
        repo().addBatch(id, 10.0, 7.0, "TEST", "NEWER-SHORT", now + 5 * day)
        val parts = repo().consume(id, 4.0)
        assertEquals(7.0, parts.single().unitCost, 1e-9)           // came from the newer batch that expires sooner
        val open = db.batchDao().openBatches(id)
        assertEquals("NEWER-SHORT", open.first().batchNumber)
    }

    @Test fun undatedStockIsSoldAfterDatedStock() = runBlocking {
        val id = product()
        repo().addBatch(id, 5.0, 1.0, "TEST")                       // no date, received first
        Thread.sleep(5)
        repo().addBatch(id, 5.0, 2.0, "TEST", "DATED", now + 30 * day)
        assertEquals(2.0, repo().consume(id, 1.0).single().unitCost, 1e-9)
    }

    @Test fun expiredStockNextInLineIsReported() = runBlocking {
        val id = product()
        repo().addBatch(id, 3.0, 5.0, "TEST", "OLD", now - 2 * day)
        repo().addBatch(id, 10.0, 5.0, "TEST", "NEW", now + 60 * day)
        assertEquals(ExpiryStatus.EXPIRED, repo().expiryCheck(id, 1.0, now).status)
        assertEquals(ExpiryStatus.OK, repo().expiryCheck(id, 0.0, now).status)
    }
}
