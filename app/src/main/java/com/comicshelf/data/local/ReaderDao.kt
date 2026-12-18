package com.comicshelf.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderDao {
    @Query("SELECT * FROM comics ORDER BY lastOpenedAt DESC, title ASC")
    fun observeAllComics(): Flow<List<ComicBookEntity>>

    @Query("SELECT * FROM comics WHERE lastOpenedAt > 0 ORDER BY lastOpenedAt DESC LIMIT 10")
    fun observeContinueReading(): Flow<List<ComicBookEntity>>

    @Query("SELECT * FROM comics WHERE uri = :uri")
    suspend fun getComic(uri: String): ComicBookEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertComic(comic: ComicBookEntity)

    @Query("UPDATE comics SET currentPage = :page, lastOpenedAt = :timestamp WHERE uri = :uri")
    suspend fun updateProgress(uri: String, page: Int, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE comics SET totalPages = :totalPages WHERE uri = :uri")
    suspend fun updateTotalPages(uri: String, totalPages: Int)

    @Query("UPDATE comics SET direction = :direction WHERE uri = :uri")
    suspend fun updateDirection(uri: String, direction: ReadingDirection)

    @Query("UPDATE comics SET coverCachePath = :path WHERE uri = :uri")
    suspend fun updateCover(uri: String, path: String)

    @Delete
    suspend fun deleteComic(comic: ComicBookEntity)

    // Bookmarks
    @Query("SELECT * FROM bookmarks WHERE comicUri = :comicUri ORDER BY pageIndex ASC")
    fun observeBookmarks(comicUri: String): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Delete
    suspend fun deleteBookmark(bookmark: BookmarkEntity)
}