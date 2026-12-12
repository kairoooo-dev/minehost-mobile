package com.minehost.mobile.core.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.minehost.mobile.core.model.InstallType
import com.minehost.mobile.core.model.ServerStatus
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val software: String,
    val mcVersion: String,
    @ColumnInfo(defaultValue = "") val buildId: String = "",
    @ColumnInfo(defaultValue = "") val buildLabel: String = "",
    @ColumnInfo(defaultValue = "") val downloadUrl: String = "",
    @ColumnInfo(defaultValue = "") val expectedSha256: String = "",
    @ColumnInfo(defaultValue = "JAR") val installType: InstallType = InstallType.JAR,
    @ColumnInfo(defaultValue = "21") val javaMajor: Int = 21,
    @ColumnInfo(defaultValue = "20") val maxPlayers: Int = 20,
    @ColumnInfo(defaultValue = "2048") val ramMb: Int = 2048,
    @ColumnInfo(defaultValue = "25565") val port: Int = 25565,
    @ColumnInfo(defaultValue = "1") val onlineMode: Boolean = true,
    @ColumnInfo(defaultValue = "0") val crossplay: Boolean = false,
    @ColumnInfo(defaultValue = "normal") val difficulty: String = "normal",
    @ColumnInfo(defaultValue = "survival") val gameMode: String = "survival",
    @ColumnInfo(defaultValue = "") val seed: String = "",
    @ColumnInfo(defaultValue = "10") val viewDistance: Int = 10,
    @ColumnInfo(defaultValue = "10") val simulationDistance: Int = 10,
    @ColumnInfo(defaultValue = "A MineHost server") val motd: String = "A MineHost server",
    @ColumnInfo(defaultValue = "1") val pvp: Boolean = true,
    @ColumnInfo(defaultValue = "1") val nether: Boolean = true,
    @ColumnInfo(defaultValue = "1") val end: Boolean = true,
    @ColumnInfo(defaultValue = "0") val commandBlocks: Boolean = false,
    @ColumnInfo(defaultValue = "0") val allowFlight: Boolean = false,
    @ColumnInfo(defaultValue = "0") val eulaAccepted: Boolean = false,
    @ColumnInfo(defaultValue = "STOPPED") val status: ServerStatus = ServerStatus.NOT_INSTALLED,
    @ColumnInfo(defaultValue = "") val statusDetail: String = "",
    @ColumnInfo(defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    val lastStartedAt: Long? = null,
    val lastStoppedAt: Long? = null,
    @ColumnInfo(defaultValue = "") val jvmFlags: String = "",
    @ColumnInfo(defaultValue = "0") val installedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val installedBytes: Long = 0,
)

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE id = :id")
    fun observe(id: Long): Flow<ServerEntity?>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun get(id: Long): ServerEntity?

    @Query("SELECT * FROM servers")
    suspend fun getAll(): List<ServerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: ServerEntity): Long

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE servers SET status = :status, statusDetail = :detail WHERE id = :id")
    suspend fun updateStatus(id: Long, status: ServerStatus, detail: String = "")

    @Query("UPDATE servers SET lastStartedAt = :time WHERE id = :id")
    suspend fun markStarted(id: Long, time: Long)

    @Query("UPDATE servers SET lastStoppedAt = :time, status = 'STOPPED' WHERE id = :id")
    suspend fun markStopped(id: Long, time: Long)

    @Query("UPDATE servers SET installedAt = :time, installedBytes = :bytes, status = 'STOPPED' WHERE id = :id")
    suspend fun markInstalled(id: Long, time: Long, bytes: Long)

    @Query("UPDATE servers SET status = 'STOPPED' WHERE status IN ('RUNNING','STARTING','STOPPING','INSTALLING')")
    suspend fun resetTransientStatuses()
}

@Database(entities = [ServerEntity::class], version = 2, exportSchema = false)
abstract class MineHostDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao

    companion object {
        /**
         * Adding Bedrock crossplay keeps every existing server intact. A
         * destructive fallback would wipe the server list on upgrade, so this
         * migration only adds the new column with a safe default.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE servers ADD COLUMN crossplay INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
