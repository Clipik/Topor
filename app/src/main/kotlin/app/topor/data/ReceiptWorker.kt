package app.topor.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.time.LocalDate

/**
 * Reads one receipt photo and stores what it says. The system runs it, not a screen, and it runs as a foreground
 * service: phones pause ordinary background work soon after the app leaves the screen. If the process is stopped
 * halfway all the same, the work starts over by itself.
 */
class ReceiptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.repo
        val id = inputData.getLong(ID, 0)
        val pending = repo.pendingReceipt(id) ?: return Result.success()
        // Stopped after the answer was stored but before the system heard about it: do not pay for it twice.
        if (pending.result != null) return Result.success()
        val config = repo.settings.llm.first() ?: return failed(repo, id, "Не настроено распознавание")

        // Refused when the work begins with the app already away; then it goes on as an ordinary job.
        try {
            setForeground(foregroundInfo())
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
        }

        val answer = runInterruptible(Dispatchers.IO) {
            val bytes = runCatching { File(pending.path).readBytes() }.getOrNull()
            if (bytes == null) LlmResult.Fail("Фото чека не найдено") else LlmClient(config).readReceipt(bytes)
        }
        return when (answer) {
            is LlmResult.Ok -> {
                val r = answer.value
                val today = LocalDate.now()
                // Settled now: the user may come back to check it on another day.
                repo.setReceiptResult(
                    id,
                    r.copy(date = r.date?.takeIf { it <= today } ?: today, currency = r.currency ?: repo.settings.currency.first()),
                )
                ReceiptNotices.finished(applicationContext, id, "Чек распознан", "${r.store}. Проверьте и сохраните")
                Result.success()
            }
            is LlmResult.Fail -> failed(repo, id, answer.reason)
        }
    }

    /** Before Android 12 the system asks for this itself, to start urgent work. */
    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    private fun foregroundInfo(): ForegroundInfo {
        val notification = ReceiptNotices.reading(applicationContext)
        val noticeId = READING_NOTICE + inputData.getLong(ID, 0).toInt()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(noticeId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(noticeId, notification)
        }
    }

    private suspend fun failed(repo: Repository, id: Long, reason: String): Result {
        repo.markReceiptFailed(id)
        ReceiptNotices.finished(applicationContext, id, "Не удалось распознать чек", reason)
        return Result.failure(workDataOf(REASON to reason))
    }

    companion object {
        private const val ID = "id"
        private const val REASON = "reason"
        private const val READING_NOTICE = 1000

        private fun name(id: Long) = "receipt-$id"

        /** Starts reading the receipt; does nothing when it is already being read. */
        suspend fun start(context: Context, id: Long) {
            val request = OneTimeWorkRequestBuilder<ReceiptWorker>()
                .setInputData(workDataOf(ID to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(id), ExistingWorkPolicy.KEEP, request).await()
        }

        /** Picks up receipts left unread, for instance when the phone stopped the app together with its work. */
        suspend fun resumeAll(context: Context) {
            val repo = context.repo
            val left = repo.pendingReceipts.first().filter { it.result == null && !it.failed }
            if (left.isEmpty() || repo.settings.llm.first() == null) return
            left.forEach { start(context, it.id) }
        }

        fun watch(context: Context, id: Long): Flow<WorkInfo?> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name(id)).map { it.lastOrNull() }

        /** Why the work failed, for the user. */
        fun reason(info: WorkInfo): String = info.outputData.getString(REASON) ?: "Распознавание прервалось"
    }
}
