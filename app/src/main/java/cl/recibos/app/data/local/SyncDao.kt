package cl.recibos.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Comprobantes con cambios que aún no llegan a Google Sheets. [revision] crece con cada cambio:
 * si un comprobante cambia mientras se envía, sigue pendiente.
 */
@Entity(tableName = "sync_pending")
data class SyncPendingEntity(
    @PrimaryKey val number: Int,
    val revision: Long,
)

@Dao
interface SyncDao {
    @Query(
        "INSERT OR REPLACE INTO sync_pending (number, revision) " +
            "VALUES (:number, COALESCE((SELECT MAX(revision) FROM sync_pending), 0) + 1)",
    )
    suspend fun markPending(number: Int)

    @Query("INSERT OR IGNORE INTO sync_pending (number, revision) SELECT number, 0 FROM receipts WHERE number IS NOT NULL")
    suspend fun markAllPending()

    @Query("SELECT * FROM sync_pending ORDER BY number LIMIT :limit")
    suspend fun pending(limit: Int): List<SyncPendingEntity>

    @Query("DELETE FROM sync_pending WHERE number = :number AND revision = :revision")
    suspend fun clear(number: Int, revision: Long)

    @Query("SELECT COUNT(*) FROM sync_pending")
    fun observeCount(): Flow<Int>
}
