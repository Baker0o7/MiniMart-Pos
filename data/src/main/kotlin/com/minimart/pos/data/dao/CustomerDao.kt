package com.minimart.pos.data.dao

import androidx.room.*
import com.minimart.pos.data.entity.CreditTransaction
import com.minimart.pos.data.entity.Customer
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {

    @Query("SELECT * FROM customers ORDER BY name ASC")
    fun getAllCustomers(): Flow<List<Customer>>

    @Query("SELECT * FROM customers WHERE name LIKE '%' || :q || '%' OR phone LIKE '%' || :q || '%' ORDER BY name ASC")
    fun searchCustomers(q: String): Flow<List<Customer>>

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun getCustomerById(id: Long): Customer?

    @Query("SELECT * FROM customers WHERE name = :name COLLATE NOCASE AND phone = '' LIMIT 1")
    suspend fun getCustomerByNameNoPhone(name: String): Customer?

    @Query("SELECT * FROM customers ORDER BY id ASC")
    suspend fun getAllCustomersList(): List<Customer>

    @Query("SELECT * FROM customers WHERE phone = :phone LIMIT 1")
    suspend fun getCustomerByPhone(phone: String): Customer?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomer(customer: Customer): Long

    @Update
    suspend fun updateCustomer(customer: Customer)

    @Delete
    suspend fun deleteCustomer(customer: Customer)

    @Query("UPDATE customers SET creditBalance = ROUND(creditBalance + :amount, 2), totalPurchases = ROUND(totalPurchases + :purchase, 2), visitCount = visitCount + :visit WHERE id = :id")
    suspend fun updateBalance(id: Long, amount: Double, purchase: Double = 0.0, visit: Int = 0)

    // Credit transactions
    @Insert
    suspend fun insertCreditTx(tx: CreditTransaction): Long

    @Query("SELECT * FROM credit_transactions WHERE saleId = :saleId AND type = 'CREDIT_USED'")
    suspend fun getCreditUsedForSale(saleId: Long): List<CreditTransaction>

    @Query("SELECT * FROM credit_transactions WHERE customerId = :customerId ORDER BY createdAt DESC LIMIT 200")
    fun getTransactions(customerId: Long): Flow<List<CreditTransaction>>

    @Query("SELECT COUNT(*) FROM customers")
    fun getCustomerCount(): Flow<Int>

    @Query("SELECT * FROM customers WHERE creditBalance > 0 ORDER BY creditBalance DESC")
    fun getCustomersWithCredit(): Flow<List<Customer>>

    // Bug fix: was `SELECT SUM(creditBalance)`, which nets negative balances (customers
    // who OWE money) against positive balances (customers with wallet credit) into one
    // meaningless combined figure — e.g. a customer owing 500 and another holding 300
    // wallet credit summed to -200, which represents neither "total owed to the shop"
    // nor "total wallet credit held". "Outstanding" means money owed TO the shop, so
    // this now sums only the negative (debt) balances and returns it as a positive
    // amount — matching the "Owed to Shop" terminology already used in
    // CreditOverviewScreen. (This DAO method is currently unused by any screen, but
    // left correct so it can't silently reintroduce the bug if wired up later.)
    @Query("SELECT ROUND(-SUM(creditBalance), 2) FROM customers WHERE creditBalance < 0")
    fun getTotalCreditOutstanding(): Flow<Double?>

    /** Money customers paid in against their account during a period, in whole cents. */
    @Query("SELECT COALESCE(SUM(CAST(ROUND(amount * 100) AS INTEGER)), 0) FROM credit_transactions WHERE type = 'CREDIT_ADDED' AND createdAt >= :start AND createdAt < :end")
    suspend fun paymentsReceivedCents(start: Long, end: Long): Long

    /** What customers owe on account right now, in whole cents. */
    @Query("SELECT COALESCE(SUM(CAST(ROUND(-creditBalance * 100) AS INTEGER)), 0) FROM customers WHERE creditBalance < 0")
    suspend fun owedByCustomersCents(): Long
}
