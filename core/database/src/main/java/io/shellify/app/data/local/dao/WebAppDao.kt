package io.shellify.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.shellify.app.data.local.entity.WebAppEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WebAppDao {
    @Query("SELECT * FROM web_apps ORDER BY updatedAt DESC")
    fun getAll(): Flow<List<WebAppEntity>>

    @Query("SELECT * FROM web_apps WHERE categoryId = :categoryId ORDER BY updatedAt DESC")
    fun getByCategory(categoryId: Long): Flow<List<WebAppEntity>>

    @Query("SELECT * FROM web_apps WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WebAppEntity?

    @Query("SELECT * FROM web_apps WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): WebAppEntity?

    @Query("SELECT * FROM web_apps WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): WebAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: WebAppEntity): Long

    @Update
    suspend fun update(entity: WebAppEntity)

    /** One transaction, so nothing that is saved in between gets lost. */
    @Transaction
    suspend fun change(id: Long, change: (WebAppEntity) -> WebAppEntity): WebAppEntity? {
        val changed = change(getById(id) ?: return null)
        update(changed)
        return changed
    }

    @Delete
    suspend fun delete(entity: WebAppEntity)

    @Query("DELETE FROM web_apps WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM web_apps")
    suspend fun deleteAll()
}
