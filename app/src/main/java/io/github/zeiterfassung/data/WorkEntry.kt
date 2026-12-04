package io.github.zeiterfassung.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import io.github.zeiterfassung.logic.Session
import kotlinx.coroutines.flow.Flow

/** Eine Zeile in der Datenbank: Check-in-Zeit und (später) Check-out-Zeit in Millisekunden. */
@Entity(tableName = "work_entries")
data class WorkEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startMillis: Long,
    val endMillis: Long? = null,
) {
    fun toSession() = Session(id, startMillis, endMillis)
}

@Dao
interface WorkEntryDao {
    @Query("SELECT * FROM work_entries ORDER BY startMillis DESC")
    fun observeAll(): Flow<List<WorkEntry>>

    @Query("SELECT * FROM work_entries ORDER BY startMillis ASC")
    suspend fun getAll(): List<WorkEntry>

    @Query("SELECT * FROM work_entries WHERE endMillis IS NULL ORDER BY startMillis DESC LIMIT 1")
    suspend fun getOpen(): WorkEntry?

    @Insert
    suspend fun insert(entry: WorkEntry): Long

    @Update
    suspend fun update(entry: WorkEntry)

    @Delete
    suspend fun delete(entry: WorkEntry)
}

@Database(entities = [WorkEntry::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun workEntryDao(): WorkEntryDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "zeiterfassung.db",
                ).build().also { instance = it }
            }
    }
}
