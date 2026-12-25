package app.topor.data

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.time.LocalDate

/**
 * Reads one receipt photo and stores what it says. The system runs it, not a screen, so it goes on when the app
 * is minimized, and starts over by itself if the app's process is stopped halfway.
 */
class ReceiptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = applicationContext.repo
        val id = inputData.getLong(ID, 0)
        val pending = repo.pendingReceipt(id) ?: return Result.success()
        // Stopped after the answer was stored but before the system heard about it: do not pay for it twice.
        if (pending.result != null) return Result.success()
        val config = repo.settings.llm.first() ?: return failed(repo, id, "Не настроено распознавание")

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
                Result.success()
            }
            is LlmResult.Fail -> failed(repo, id, answer.reason)
        }
    }

    private suspend fun failed(repo: Repository, id: Long, reason: String): Result {
        repo.markReceiptFailed(id)
        return Result.failure(workDataOf(REASON to reason))
    }

    companion object {
        private const val ID = "id"
        private const val REASON = "reason"

        private fun name(id: Long) = "receipt-$id"

        /** Starts reading the receipt; does nothing when it is already being read. */
        suspend fun start(context: Context, id: Long) {
            val request = OneTimeWorkRequestBuilder<ReceiptWorker>()
                .setInputData(workDataOf(ID to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .apply {
                    // Before Android 12 urgent work needs a notification of its own; ordinary work starts at once there anyway.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(id), ExistingWorkPolicy.KEEP, request).await()
        }

        fun watch(context: Context, id: Long): Flow<WorkInfo?> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name(id)).map { it.lastOrNull() }

        /** Why the work failed, for the user. */
        fun reason(info: WorkInfo): String = info.outputData.getString(REASON) ?: "Распознавание прервалось"
    }
}
