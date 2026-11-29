package com.minimart.pos.data.repository

import com.minimart.pos.data.db.AppDatabase
import com.minimart.pos.data.entity.ShiftStatus
import com.minimart.pos.data.entity.User
import com.minimart.pos.data.entity.UserRole
import com.minimart.pos.util.ApprovalThrottle
import com.minimart.pos.util.CashierDayInput
import com.minimart.pos.util.Money
import com.minimart.pos.util.PinHasher
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Result of a supervisor entering their PIN. */
sealed class ApprovalResult {
    data class Approved(val supervisor: User) : ApprovalResult()
    object Wrong : ApprovalResult()
    data class Locked(val seconds: Int) : ApprovalResult()
}

/**
 * Lets a cashier get an owner's or manager's approval for a discount, refund or void by having them type their PIN.
 * Wrong PINs lock the keypad for a while so a cashier cannot guess their way through. The throttle lives in
 * memory on purpose: restarting the app is not a way to reset it for long, because every attempt is also slow to verify.
 */
@Singleton
class ApprovalRepository(private val db: AppDatabase, private val verifyPin: (pin: String, storedHash: String) -> Boolean) {
    @Inject constructor(db: AppDatabase, hasher: PinHasher) : this(db, { pin, hash -> hasher.verify(pin, hash) })

    private var throttle = ApprovalThrottle()
    private val lock = Any()

    suspend fun approve(pin: String, now: Long = System.currentTimeMillis()): ApprovalResult {
        synchronized(lock) { if (throttle.isLocked(now)) return ApprovalResult.Locked(throttle.secondsLeft(now)) }
        val supervisors = db.userDao().getAllUsers().first().filter { it.isActive && (it.role == UserRole.OWNER || it.role == UserRole.MANAGER) }
        val match = if (pin.isBlank()) null else supervisors.firstOrNull { verifyPin(pin, it.pinHash) }
        synchronized(lock) {
            if (match != null) { throttle = ApprovalThrottle(); return ApprovalResult.Approved(match) }
            throttle = throttle.failed(now)
            return if (throttle.isLocked(now)) ApprovalResult.Locked(throttle.secondsLeft(now)) else ApprovalResult.Wrong
        }
    }
}

/** Gathers the cashier report's figures for a period: sales, shifts and no-sale drawer opens. Reads only. */
@Singleton
class CashierReportRepository @Inject constructor(private val db: AppDatabase, private val settings: SettingsRepository) {
    suspend fun inputs(start: Long, end: Long): List<CashierDayInput> {
        val rows = db.saleDao().cashierSales(start, end)
        val shifts = db.shiftDao().getRecentShifts(start).first().filter { it.clockIn < end }
        val users = db.userDao().getAllUsers().first().associateBy { it.id }
        val ids = (rows.map { it.cashierId } + shifts.map { it.cashierId }).toSet()
        return ids.map { id ->
            val r = rows.firstOrNull { it.cashierId == id }
            val mine = shifts.filter { it.cashierId == id }
            val closed = mine.filter { it.status == ShiftStatus.CLOSED }
            val noSales = mine.sumOf { settings.noSaleOpens(it.id) }
            CashierDayInput(
                id, users[id]?.displayName ?: mine.firstOrNull()?.cashierName ?: "#$id",
                r?.sales ?: 0, Money.fromCents(r?.salesCents ?: 0L), Money.fromCents(r?.discountCents ?: 0L),
                r?.refunds ?: 0, Money.fromCents(r?.refundCents ?: 0L), r?.voids ?: 0, Money.fromCents(r?.voidCents ?: 0L),
                noSales, mine.size,
                closed.map { Money.fromDouble(it.cashDiscrepancy) }.fold(Money.ZERO) { a, b -> a + b }
            )
        }
    }
}
