package cl.recibos.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cl.recibos.app.RecibosApp
import java.util.concurrent.TimeUnit

/** Envía la copia en segundo plano cuando hay internet, aunque la app esté cerrada. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        (applicationContext as RecibosApp).container.sync.push()
        Result.success()
    } catch (e: SyncException) {
        if (e.retryable) Result.retry() else Result.failure()
    }

    companion object {
        private const val NAME = "google-sheets"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            // Reemplazar es seguro: lo que no alcanzó a confirmarse sigue pendiente y se reenvía.
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
