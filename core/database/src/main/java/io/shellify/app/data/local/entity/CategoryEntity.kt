package io.shellify.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortIndex: Int = 0,
    val icon: String = "folder",
    val color: String = "#6D28D9",
    // Backups from before this column omit it; without a SQL default their rows fail to restore.
    @ColumnInfo(defaultValue = "0")
    val sharedSpace: Boolean = false,
)
