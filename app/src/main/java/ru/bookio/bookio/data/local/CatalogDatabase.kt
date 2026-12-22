package ru.bookio.bookio.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(
    tableName = "catalog_snapshots",
    primaryKeys = ["origin", "scope", "kind", "requestKey", "pageOffset"],
)
internal data class CatalogSnapshotRow(
    val origin: String,
    val scope: String,
    val kind: String,
    val requestKey: String,
    val pageOffset: Int,
    val pageLimit: Int,
    val total: Int,
    val sequence: String,
    val loadedAtMillis: Long,
    val itemIds: String,
    val payload: String,
)

@Dao
internal interface CatalogSnapshotDao {
    @Query("""
        SELECT * FROM catalog_snapshots
        WHERE origin = :origin AND scope = :scope AND kind = :kind AND requestKey = :key
        ORDER BY pageOffset
    """)
    suspend fun rows(origin: String, scope: String, kind: String, key: String): List<CatalogSnapshotRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: CatalogSnapshotRow)

    @Query("""
        DELETE FROM catalog_snapshots
        WHERE origin = :origin AND scope = :scope AND kind = :kind AND requestKey = :key
            AND pageOffset >= :offset
    """)
    suspend fun deleteFrom(origin: String, scope: String, kind: String, key: String, offset: Int)

    @Query("""
        DELETE FROM catalog_snapshots
        WHERE origin = :origin AND (
            (kind = 'card' AND (:bookId IS NULL OR requestKey = :bookId))
            OR (kind = 'books' AND (:allPages OR sequence IN (
                SELECT sequence FROM catalog_snapshots
                WHERE origin = :origin AND kind = 'books' AND instr(itemIds, '|' || :bookId || '|') > 0
            )))
            OR (kind = 'genres' AND :genres)
        )
    """)
    suspend fun invalidate(origin: String, bookId: String?, allPages: Boolean, genres: Boolean)

    @Query("DELETE FROM catalog_snapshots WHERE origin = :origin AND scope = :scope")
    suspend fun deleteScope(origin: String, scope: String)

    @Query("DELETE FROM catalog_snapshots WHERE loadedAtMillis < :oldest OR loadedAtMillis > :now")
    suspend fun deleteExpired(oldest: Long, now: Long)

    @Query("""
        DELETE FROM catalog_snapshots WHERE rowid IN (
            SELECT rowid FROM catalog_snapshots ORDER BY loadedAtMillis DESC, rowid DESC
            LIMIT -1 OFFSET :maxRows
        )
    """)
    suspend fun trim(maxRows: Int)
}

@Database(entities = [CatalogSnapshotRow::class], version = 1, exportSchema = true)
internal abstract class CatalogDatabase : RoomDatabase() {
    abstract fun snapshots(): CatalogSnapshotDao

    companion object {
        const val FILE_NAME = "bookio-catalog.db"
    }
}
