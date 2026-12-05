package com.example.dosagecalculator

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

@Entity(tableName = "dose_logs")
data class DoseLogEntity(
    @PrimaryKey val id: String,
    val takenAtMillis: Long,
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val site: String,
    val kitId: String? = null
) {
    fun toInjectionEntry(): InjectionEntry = InjectionEntry(
        id = id,
        takenAtMillis = takenAtMillis,
        compound = compound,
        doseAmount = doseAmount,
        doseUnit = doseUnit,
        site = site,
        kitId = kitId
    )

    companion object {
        fun fromInjectionEntry(entry: InjectionEntry): DoseLogEntity = DoseLogEntity(
            id = entry.id,
            takenAtMillis = entry.takenAtMillis,
            compound = entry.compound,
            doseAmount = entry.doseAmount,
            doseUnit = entry.doseUnit,
            site = entry.site,
            kitId = entry.kitId
        )
    }
}

@Entity(tableName = "hgh_kits")
data class HghKitEntity(
    @PrimaryKey val id: String,
    val name: String,
    val totalVials: Int,
    val vialCapacityIu: Double,
    val dailyDoseIu: Double,
    val cadence: String,
    val startedAtMillis: Long,
    val finishedAtMillis: Long? = null,
    val compound: String = HGH_COMPOUND,
    val bacWaterMl: Double = 2.0
) {
    fun toHghKit(): HghKit = HghKit(
        id = id,
        name = name,
        totalVials = totalVials,
        vialCapacityIu = vialCapacityIu,
        dailyDoseIu = dailyDoseIu,
        cadence = HghCadence.fromKey(cadence),
        startedAtMillis = startedAtMillis,
        finishedAtMillis = finishedAtMillis,
        compound = compound,
        bacWaterMl = bacWaterMl
    )

    companion object {
        fun fromHghKit(kit: HghKit): HghKitEntity = HghKitEntity(
            id = kit.id,
            name = kit.name,
            totalVials = kit.totalVials,
            vialCapacityIu = kit.vialCapacityIu,
            dailyDoseIu = kit.dailyDoseIu,
            cadence = kit.cadence.name,
            startedAtMillis = kit.startedAtMillis,
            finishedAtMillis = kit.finishedAtMillis,
            compound = kit.compound,
            bacWaterMl = kit.bacWaterMl
        )
    }
}

@Dao
interface DoseLogDao {
    @Query("SELECT * FROM dose_logs ORDER BY takenAtMillis DESC")
    suspend fun getAll(): List<DoseLogEntity>

    @Query("SELECT * FROM dose_logs ORDER BY takenAtMillis DESC")
    fun getAllSync(): List<DoseLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: DoseLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSync(log: DoseLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<DoseLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAllSync(logs: List<DoseLogEntity>)

    @Query("DELETE FROM dose_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM dose_logs")
    suspend fun deleteAll()

    @Query("DELETE FROM dose_logs")
    fun deleteAllSync()
}

@Dao
interface HghKitDao {
    @Query("SELECT * FROM hgh_kits ORDER BY startedAtMillis DESC")
    suspend fun getAll(): List<HghKitEntity>

    @Query("SELECT * FROM hgh_kits ORDER BY startedAtMillis DESC")
    fun getAllSync(): List<HghKitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(kit: HghKitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSync(kit: HghKitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(kits: List<HghKitEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAllSync(kits: List<HghKitEntity>)

    @Query("DELETE FROM hgh_kits WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM hgh_kits")
    suspend fun deleteAll()

    @Query("DELETE FROM hgh_kits")
    fun deleteAllSync()
}

@Database(entities = [DoseLogEntity::class, HghKitEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun doseLogDao(): DoseLogDao
    abstract fun hghKitDao(): HghKitDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase? {
            return try {
                INSTANCE ?: synchronized(this) {
                    val instance = Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "dosage_calculator.db"
                    ).allowMainThreadQueries().build()
                    INSTANCE = instance
                    instance
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
