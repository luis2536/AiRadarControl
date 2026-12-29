package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "camo_components")
data class CamoComponentEntity(
    @PrimaryKey val componentId: String,
    val aircraftReg: String,
    val partName: String,
    val ataChapter: String,
    val hoursAccumulated: Double,
    val tboHoursLimit: Double,
    val cyclesAccumulated: Int,
    val tboCyclesLimit: Int,
    val vibrationRms: Double,
    val egtMarginC: Double,
    val updatedAtEpochMs: Long,
)

@Entity(tableName = "cpdlc_logs")
data class CpdlcLogEntity(
    @PrimaryKey val id: String,
    val callsign: String,
    val messageType: String,
    val clearanceText: String,
    val acknowledged: Boolean,
    val timestampEpochMs: Long,
)

@Dao
interface AegisDao {
    @Query("SELECT * FROM camo_components ORDER BY aircraftReg ASC, componentId ASC")
    fun observeCamoComponents(): Flow<List<CamoComponentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCamoComponent(item: CamoComponentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCamoComponents(items: List<CamoComponentEntity>)

    @Query("SELECT COUNT(*) FROM camo_components")
    suspend fun countCamoComponents(): Int

    @Query("SELECT * FROM cpdlc_logs ORDER BY timestampEpochMs DESC")
    fun observeCpdlcLogs(): Flow<List<CpdlcLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCpdlcLog(log: CpdlcLogEntity)

    @Query("UPDATE cpdlc_logs SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledgeCpdlcLog(id: String)

    @Query("SELECT COUNT(*) FROM cpdlc_logs")
    suspend fun countCpdlcLogs(): Int
}

@Database(
    entities = [CamoComponentEntity::class, CpdlcLogEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AegisDatabase : RoomDatabase() {
    abstract fun aegisDao(): AegisDao

    companion object {
        @Volatile
        private var instance: AegisDatabase? = null

        fun getInstance(context: Context): AegisDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AegisDatabase::class.java,
                    "aegis_atc_local.db",
                ).build().also { instance = it }
            }
        }
    }
}
