package com.minimart.pos.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.minimart.pos.MainActivity
import com.minimart.pos.util.BackupManager
import com.minimart.pos.util.Lang
import com.minimart.pos.util.OffPhoneBackup
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Reminds the owner to send a backup copy off the phone when there is internet and the last copy is a week old.
 * It never uploads anything itself: the owner picks where it goes (Drive, WhatsApp, email) from the share sheet,
 * and the backup is passphrase-encrypted before it can leave the phone.
 */
@HiltWorker
class OffPhoneBackupReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val installedAt = runCatching {
            applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0).firstInstallTime
        }.getOrDefault(now)
        if (!OffPhoneBackup.shouldRemind(BackupManager.lastSharedAt(applicationContext), BackupManager.lastRemindedAt(applicationContext), installedAt, now))
            return Result.success()
        // Nothing worth backing up until the first automatic backup has run.
        if (BackupManager.lastVerifiedBackupAt(applicationContext) <= 0L) return Result.success()

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, Lang.t("Backup reminders", "تذكيرات النسخ الاحتياطي"), NotificationManager.IMPORTANCE_DEFAULT
        ))
        val open = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_NAVIGATE_TO, "settings")
        }
        val pending = PendingIntent.getActivity(applicationContext, 7, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = Lang.t(
            "Send a backup copy to Google Drive, WhatsApp or email so your sales are safe if this phone is lost. Open Settings, Data & Backup.",
            "أرسل نسخة احتياطية إلى Google Drive أو واتساب أو البريد لتبقى مبيعاتك آمنة إذا فُقد هذا الهاتف. افتح الإعدادات ثم البيانات والنسخ الاحتياطي."
        )
        nm.notify(NOTIFICATION_ID, NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(Lang.t("Time to back up off this phone", "حان وقت نسخ البيانات خارج هذا الهاتف"))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending).setAutoCancel(true).build())
        BackupManager.recordReminded(applicationContext, now)
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "off_phone_backup_reminder"
        private const val CHANNEL_ID = "backup_reminders"
        private const val NOTIFICATION_ID = 1007

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<OffPhoneBackupReminderWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
