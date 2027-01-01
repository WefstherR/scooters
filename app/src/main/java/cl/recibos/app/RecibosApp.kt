package cl.recibos.app

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import cl.recibos.app.data.legacy.LegacyImporter
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.repository.CatalogRepository
import cl.recibos.app.data.repository.ReceiptRepository
import cl.recibos.app.data.repository.SellerRepository
import cl.recibos.app.data.sync.GoogleAccess
import cl.recibos.app.data.sync.SyncRepository
import cl.recibos.app.data.sync.SyncSettings
import cl.recibos.app.data.sync.SyncWorker
import cl.recibos.app.export.LogoStorage
import cl.recibos.app.export.ReceiptExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal val Context.sellerDataStore by preferencesDataStore(name = "seller")

/** Contenedor de dependencias manual: simple, sin librerías extra y fácil de reemplazar por Hilt. */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database: AppDatabase by lazy { AppDatabase.create(appContext) }
    val receipts: ReceiptRepository by lazy {
        ReceiptRepository(database, catalog = catalog, onIssuedChanged = { sync.onReceiptsChanged() })
    }
    val google: GoogleAccess by lazy { GoogleAccess(appContext) }
    val catalog: CatalogRepository by lazy { CatalogRepository(database) }
    val sync: SyncRepository by lazy {
        SyncRepository(
            database, SyncSettings(appContext.sellerDataStore), receipts, seller, google, scope,
            schedule = { SyncWorker.schedule(appContext) },
        )
    }
    val seller: SellerRepository by lazy { SellerRepository(appContext.sellerDataStore) }
    val legacy: LegacyImporter by lazy { LegacyImporter(appContext, receipts, seller) }
    val exporter: ReceiptExporter by lazy { ReceiptExporter(appContext) }
    val logos: LogoStorage by lazy { LogoStorage(appContext) }
}

class RecibosApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
