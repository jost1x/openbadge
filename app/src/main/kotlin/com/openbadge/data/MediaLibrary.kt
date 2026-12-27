package com.openbadge.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "media_assets")
data class MediaAsset(
    @PrimaryKey val id: String,
    val title: String,
    val filePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val addedAt: Long,
    val favorite: Boolean = false,
)

@Entity(tableName = "transfer_history")
data class TransferRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaTitle: String,
    val badgeAddress: String,
    val badgeName: String?,
    val completedAt: Long,
    val succeeded: Boolean,
    val details: String,
)

@Entity(tableName = "prepared_cache")
data class PreparedMediaCache(
    @PrimaryKey val key: String,
    val payloadPath: String,
    val previewPath: String,
    val isAnimation: Boolean,
    val frameCount: Int,
    val sizeBytes: Long,
)

@Dao
interface MediaLibraryDao {
    @Query("SELECT * FROM media_assets ORDER BY addedAt DESC")
    fun observeAssets(): Flow<List<MediaAsset>>

    @Query("SELECT * FROM media_assets WHERE id = :id LIMIT 1")
    suspend fun getAsset(id: String): MediaAsset?

    @Upsert
    suspend fun saveAsset(asset: MediaAsset)

    @Query("UPDATE media_assets SET favorite = NOT favorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("DELETE FROM media_assets WHERE id = :id")
    suspend fun deleteAsset(id: String)

    @Query("SELECT * FROM transfer_history ORDER BY completedAt DESC LIMIT 100")
    fun observeHistory(): Flow<List<TransferRecord>>

    @Upsert
    suspend fun addTransfer(record: TransferRecord)

    @Query("DELETE FROM transfer_history")
    suspend fun clearHistory()

    @Query("SELECT * FROM prepared_cache WHERE `key` = :key LIMIT 1")
    suspend fun getPreparedCache(key: String): PreparedMediaCache?

    @Upsert
    suspend fun savePreparedCache(cache: PreparedMediaCache)

    @Query("DELETE FROM prepared_cache WHERE `key` = :key")
    suspend fun deletePreparedCache(key: String)

    @Query("SELECT * FROM prepared_cache")
    suspend fun allPreparedCache(): List<PreparedMediaCache>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM prepared_cache")
    fun observePreparedCacheBytes(): Flow<Long>
}

@Database(entities = [MediaAsset::class, TransferRecord::class, PreparedMediaCache::class], version = 1, exportSchema = false)
abstract class OpenBadgeDatabase : RoomDatabase() {
    abstract fun mediaLibraryDao(): MediaLibraryDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): OpenBadgeDatabase =
        Room.databaseBuilder(context, OpenBadgeDatabase::class.java, "openbadge.db").build()

    @Provides
    fun mediaLibraryDao(database: OpenBadgeDatabase): MediaLibraryDao = database.mediaLibraryDao()
}

/** Keeps imported source media in private app storage so the library works offline. */
@Singleton
class MediaLibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MediaLibraryDao,
) {
    val assets: Flow<List<MediaAsset>> = dao.observeAssets()
    val history: Flow<List<TransferRecord>> = dao.observeHistory()
    val preparedCacheBytes: Flow<Long> = dao.observePreparedCacheBytes()

    suspend fun import(uri: Uri): MediaAsset {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val title = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?.takeIf(String::isNotBlank) ?: "media-${System.currentTimeMillis()}"
        val folder = File(context.filesDir, "media").apply { mkdirs() }
        val file = File(folder, "${java.util.UUID.randomUUID()}-${title.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
        try {
            resolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMPORT_BYTES) throw IOException("Media exceeds the 128 MB import limit")
                        output.write(buffer, 0, count)
                    }
                    val item = MediaAsset(
                        id = file.nameWithoutExtension,
                        title = title,
                        filePath = file.absolutePath,
                        mimeType = mime,
                        sizeBytes = total,
                        addedAt = System.currentTimeMillis(),
                    )
                    dao.saveAsset(item)
                    return item
                }
            } ?: throw IOException("Unable to open selected media")
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    suspend fun getAsset(id: String): MediaAsset? = dao.getAsset(id)
    suspend fun toggleFavorite(id: String) = dao.toggleFavorite(id)

    suspend fun saveGeneratedPng(title: String, bytes: ByteArray): MediaAsset {
        val folder = File(context.filesDir, "media").apply { mkdirs() }
        val file = File(folder, "${java.util.UUID.randomUUID()}-generated.png")
        file.writeBytes(bytes)
        val asset = MediaAsset(
            id = file.nameWithoutExtension,
            title = title,
            filePath = file.absolutePath,
            mimeType = "image/png",
            sizeBytes = bytes.size.toLong(),
            addedAt = System.currentTimeMillis(),
        )
        dao.saveAsset(asset)
        return asset
    }

    suspend fun deleteAsset(asset: MediaAsset) {
        dao.deleteAsset(asset.id)
        File(asset.filePath).delete()
        dao.allPreparedCache().filter { it.key.startsWith("${asset.id}_") }.forEach { cache ->
            File(cache.payloadPath).delete()
            File(cache.previewPath).delete()
            dao.deletePreparedCache(cache.key)
        }
    }

    suspend fun recordTransfer(record: TransferRecord) = dao.addTransfer(record)
    suspend fun clearHistory() = dao.clearHistory()

    suspend fun readPreparedCache(key: String): CachedPreparation? {
        val entry = dao.getPreparedCache(key) ?: return null
        val payload = File(entry.payloadPath)
        val preview = File(entry.previewPath)
        if (!payload.isFile || !preview.isFile) {
            dao.deletePreparedCache(key)
            return null
        }
        return CachedPreparation(payload.readBytes(), preview.readBytes(), entry.isAnimation, entry.frameCount)
    }

    suspend fun savePreparedCache(key: String, payload: ByteArray, preview: ByteArray, isAnimation: Boolean, frameCount: Int) {
        val folder = File(context.filesDir, "prepared").apply { mkdirs() }
        val safeKey = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val payloadFile = File(folder, "$safeKey.bin")
        val previewFile = File(folder, "$safeKey.png")
        payloadFile.writeBytes(payload)
        previewFile.writeBytes(preview)
        dao.savePreparedCache(
            PreparedMediaCache(key, payloadFile.absolutePath, previewFile.absolutePath, isAnimation, frameCount, payload.size.toLong() + preview.size),
        )
    }

    suspend fun clearPreparedCache() {
        dao.allPreparedCache().forEach { entry ->
            File(entry.payloadPath).delete()
            File(entry.previewPath).delete()
            dao.deletePreparedCache(entry.key)
        }
    }

    private companion object { const val MAX_IMPORT_BYTES = 128L * 1024 * 1024 }
}

data class CachedPreparation(
    val payload: ByteArray,
    val preview: ByteArray,
    val isAnimation: Boolean,
    val frameCount: Int,
)
