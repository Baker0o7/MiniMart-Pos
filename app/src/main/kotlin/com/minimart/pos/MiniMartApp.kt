package com.minimart.pos

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltAndroidApp
class MiniMartApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var updateManager: com.minimart.pos.update.UpdateManager
    @Inject lateinit var settings: com.minimart.pos.data.repository.SettingsRepository
    @Inject lateinit var syncServer: com.minimart.pos.sync.SyncServer
    @Inject lateinit var productRepo: com.minimart.pos.data.repository.ProductRepository
    @Inject lateinit var mpesaPayments: com.minimart.pos.data.repository.MpesaPaymentRepository
    @Inject lateinit var integrity: com.minimart.pos.data.repository.IntegrityChecker
    @Inject lateinit var uoms: com.minimart.pos.data.repository.UomRepository

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        com.minimart.pos.util.AppLanguage.applyToCore(com.minimart.pos.util.AppLanguage.saved(this))
        com.minimart.pos.util.CrashRecorder.install(this)
        com.minimart.pos.util.ProblemRecorder.install(this)
        com.minimart.pos.util.ScanFeedback.install(this)
        // If the app has been closing right after opening, hold back background work so the till screen can be used.
        val restartLoop = com.minimart.pos.util.StartupGuard.onStart(this)
        // The main device must be reachable again after a restart without anyone opening Settings.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            launch { kotlinx.coroutines.delay(com.minimart.pos.util.CrashLoopGuard.STABLE_AFTER_MS); com.minimart.pos.util.StartupGuard.markStable(this@MiniMartApp) }
            if (restartLoop) kotlinx.coroutines.delay(com.minimart.pos.util.CrashLoopGuard.holdBackMs(true))
            // Starting WorkManager opens its own database; doing that here keeps it off the launch path.
            try {
                com.minimart.pos.worker.LowStockWorker.schedule(this@MiniMartApp)
                com.minimart.pos.worker.ExpiryAlertWorker.schedule(this@MiniMartApp)
                com.minimart.pos.worker.AutoBackupWorker.schedule(this@MiniMartApp)
                com.minimart.pos.worker.OffPhoneBackupReminderWorker.schedule(this@MiniMartApp)
                com.minimart.pos.worker.SyncWorker.schedule(this@MiniMartApp)
                com.minimart.pos.worker.MaintenanceWorker.schedule(this@MiniMartApp)
                // The instant M-Pesa inbox (Supabase) was removed; stop its old background job on phones that still have it.
                androidx.work.WorkManager.getInstance(this@MiniMartApp).cancelUniqueWork("mpesa_webhook_pull")
                // Same for the old daily cloud upload: this version has no cloud database.
                androidx.work.WorkManager.getInstance(this@MiniMartApp).cancelUniqueWork("cloud_upload")
            } catch (_: Exception) {}
            try { if (settings.dailyReport.first()) com.minimart.pos.worker.DailyReportWorker.schedule(this@MiniMartApp, settings.dailyReportHour.first(), replace = false) } catch (_: Exception) {}
            launch { try { updateManager.autoCheckIfDue() } catch (_: Exception) {} }
            // Reports add whole cents; make sure every sale's cents match its amount (normally changes nothing).
            launch { try { com.minimart.pos.util.CentRepairLog.note(this@MiniMartApp, integrity.repairSaleCents()) } catch (_: Exception) {} }
            // The managed unit list: the standard units plus any unit a product already uses (normally changes nothing).
            launch { try { uoms.ensureDefaults() } catch (_: Exception) {} }
            launch { settings.telemetryOptIn.collect { com.minimart.pos.util.Telemetry.apply(it) } }
            launch { settings.paperWidthMm.collect { com.minimart.pos.printer.EscPos.lineChars = com.minimart.pos.printer.EscPos.charsForPaper(it) } }
            try { productRepo.warmUp() } catch (_: Exception) {}
            try { mpesaPayments.sealLegacyRows() } catch (_: Exception) {}
            try { if (settings.syncServerEnabled.first()) syncServer.start() } catch (_: Exception) {}
        }
    }
}
