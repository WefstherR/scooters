package cl.recibos.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "saved_products")
data class SavedProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val sku: String,
    @ColumnInfo(name = "unit_price") val unitPrice: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "saved_clients")
data class SavedClientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val email: String,
    val rut: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface CatalogDao {
    /** Lo usado más recientemente aparece primero. */
    @Query("SELECT * FROM saved_products ORDER BY updated_at DESC, id DESC")
    fun observeProducts(): Flow<List<SavedProductEntity>>

    @Query("SELECT * FROM saved_clients ORDER BY updated_at DESC, id DESC")
    fun observeClients(): Flow<List<SavedClientEntity>>

    @Query("SELECT * FROM saved_products")
    suspend fun products(): List<SavedProductEntity>

    @Query("SELECT * FROM saved_clients")
    suspend fun clients(): List<SavedClientEntity>

    @Upsert suspend fun saveProduct(product: SavedProductEntity)
    @Upsert suspend fun saveClient(client: SavedClientEntity)

    @Query("DELETE FROM saved_products WHERE id = :id")
    suspend fun deleteProduct(id: Long)

    @Query("DELETE FROM saved_clients WHERE id = :id")
    suspend fun deleteClient(id: Long)
}
