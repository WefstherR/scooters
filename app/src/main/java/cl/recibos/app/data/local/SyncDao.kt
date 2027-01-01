package cl.recibos.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Comprobantes borrados en este teléfono cuyo borrado aún no llega a Google. Se identifican por
 * número y momento de emisión, porque el número puede volver a usarse al rehacerlo.
 */
@Entity(tableName = "sync_deleted", primaryKeys = ["number", "issued_at"])
data class SyncDeletedEntity(
    val number: Int,
    @ColumnInfo(name = "issued_at") val issuedAt: Long,
)

@Dao
interface SyncDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markDeleted(deleted: SyncDeletedEntity)

    @Query("SELECT * FROM sync_deleted")
    suspend fun deleted(): List<SyncDeletedEntity>

    @Query("DELETE FROM sync_deleted WHERE number = :number AND issued_at = :issuedAt")
    suspend fun clearDeleted(number: Int, issuedAt: Long)
}
