package com.comicshelf.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ComicFormat { CBZ, CBR, PDF }
enum class ReadingDirection { LTR, RTL, VERTICAL }

@Entity(tableName = "comics")
data class ComicBookEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val format: ComicFormat,
    val totalPages: Int = 0,
    val currentPage: Int = 0,
    val direction: ReadingDirection = ReadingDirection.LTR,
    val lastOpenedAt: Long = 0L,
    val coverCachePath: String? = null
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val comicUri: String,
    val pageIndex: Int,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
