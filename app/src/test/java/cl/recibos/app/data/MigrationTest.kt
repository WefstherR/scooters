package cl.recibos.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.recibos.app.data.local.AppDatabase
import cl.recibos.app.data.local.Migrations
import cl.recibos.app.data.local.toDomain
import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Verifica que actualizar la app conserve los comprobantes ya emitidos: crea una base de datos
 * con el esquema exacto de una versión anterior (app/schemas/.../N.json), la abre con la versión actual
 * y Room valida que el esquema migrado coincida con el esperado.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `version 1 conserva comprobantes y crea su medio de pago`() = checkMigration(from = 1)

    @Test fun `version 2 conserva comprobantes y agrega sku y marca vacios`() = checkMigration(from = 2)

    @Test fun `version 3 conserva comprobantes y llena los guardados`() = checkMigration(from = 3)

    @Test fun `version 4 conserva comprobantes`() = checkMigration(from = 4)

    private fun checkMigration(from: Int) = runBlocking {
        val file = context.getDatabasePath("migration-test-$from.db").apply { parentFile?.mkdirs(); delete() }
        OldDatabase.create(file, from)

        val db = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val receipt = db.receiptDao().getById(1)!!.toDomain()
            assertEquals(1, receipt.number)
            assertEquals("Ana", receipt.client.name)
            assertEquals("", receipt.client.rut)
            assertEquals(null, receipt.reservedNumber)
            assertEquals("Scooter", receipt.items.single().name)
            assertEquals("", receipt.items.single().sku)
            assertEquals(Branding(), receipt.seller.branding)
            assertEquals(listOf(PaymentPart(PaymentMethod.TRANSFER, 215_000, "OP-1")), receipt.payments)
            if (from < 4) assertEquals(listOf("Scooter" to 215_000L), db.catalogDao().products().map { it.name to it.unitPrice })
            if (from < 4) assertEquals(listOf("Ana"), db.catalogDao().clients().map { it.name })
        } finally {
            db.close()
        }
    }
}
