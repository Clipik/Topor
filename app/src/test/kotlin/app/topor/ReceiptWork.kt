package app.topor

import android.content.Context
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** The phone's scheduler for receipt photos, driven by the test: work waits until the test says there is internet. */
class ReceiptWork(private val context: Context) {
    init {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    private fun info(id: Long) = runBlocking {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow("receipt-$id").first().lastOrNull()
    }

    fun queued(id: Long) = info(id) != null
    fun finished(id: Long) = info(id)?.state?.isFinished == true

    fun internetAppears(id: Long) =
        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(info(id)!!.id)
}
