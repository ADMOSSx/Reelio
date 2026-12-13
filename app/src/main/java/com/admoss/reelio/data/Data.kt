package com.admoss.reelio.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "media")
data class Media(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val isSeries: Boolean,
    val poster: String? = null,
    val year: String = "",
    val rating: String = "",
    val genres: String = "",
    val notes: String = "",
    val favorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0,
    val progress: Float = 0f,
    val folderUri: String? = null
)

@Entity(
    tableName = "episodes",
    foreignKeys = [ForeignKey(
        entity = Media::class, parentColumns = ["id"], childColumns = ["mediaId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("mediaId")]
)
data class Episode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaId: Long,
    val season: Int,
    val number: Int,
    val name: String,
    val uri: String,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val watched: Boolean = false,
    val sizeBytes: Long = 0,
    val height: Int = 0,
    val subUri: String? = null,
    val subMime: String? = null
)

@Dao
interface MediaDao {
    @Query("SELECT * FROM media ORDER BY addedAt DESC")
    fun allMedia(): Flow<List<Media>>

    @Query("SELECT * FROM media")
    suspend fun allOnce(): List<Media>

    @Query("SELECT * FROM media WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 10")
    fun recent(): Flow<List<Media>>

    @Query("SELECT * FROM media WHERE id = :id")
    fun media(id: Long): Flow<Media?>

    @Query("SELECT * FROM media WHERE id = :id")
    suspend fun mediaOnce(id: Long): Media?

    @Query("SELECT * FROM episodes WHERE mediaId = :id ORDER BY season, number")
    fun episodes(id: Long): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE mediaId = :id ORDER BY season, number")
    suspend fun episodesOnce(id: Long): List<Episode>

    @Insert suspend fun insert(m: Media): Long
    @Insert suspend fun insertEpisodes(e: List<Episode>)
    @Update suspend fun update(m: Media)
    @Delete suspend fun delete(m: Media)

    @Query("UPDATE media SET poster = :p WHERE id = :id")
    suspend fun setPoster(id: Long, p: String?)

    @Query("UPDATE episodes SET positionMs = :pos, durationMs = :dur, watched = :w WHERE id = :id")
    suspend fun saveProgress(id: Long, pos: Long, dur: Long, w: Boolean)

    @Query("UPDATE media SET lastPlayedAt = :t, progress = :p WHERE id = :id")
    suspend fun touch(id: Long, t: Long, p: Float)

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun episode(id: Long): Episode?

    @Update suspend fun updateEpisode(e: Episode)

    @Query("DELETE FROM episodes WHERE id IN (:ids)")
    suspend fun deleteEpisodes(ids: List<Long>)
}

@Database(entities = [Media::class, Episode::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): MediaDao

    companion object {
        @Volatile private var inst: AppDb? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episodes ADD COLUMN subUri TEXT")
                db.execSQL("ALTER TABLE episodes ADD COLUMN subMime TEXT")
                db.execSQL("ALTER TABLE media ADD COLUMN folderUri TEXT")
            }
        }

        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "reelio.db")
                .addMigrations(MIGRATION_1_2).build().also { inst = it }
        }
    }
}
