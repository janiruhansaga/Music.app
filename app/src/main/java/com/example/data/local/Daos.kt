package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("SELECT * FROM songs WHERE isFavorite = 1 ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<SongEntity>>

    @Query("SELECT id FROM songs WHERE isFavorite = 1")
    fun observeFavoriteIds(): Flow<List<String>>

    @Query("SELECT * FROM songs WHERE isDownloaded = 1 ORDER BY addedAt DESC")
    fun observeDownloads(): Flow<List<SongEntity>>

    @Query("SELECT id FROM songs WHERE isDownloaded = 1")
    fun observeDownloadedIds(): Flow<List<String>>

    @Query("SELECT * FROM songs WHERE id = :songId LIMIT 1")
    suspend fun getSongById(songId: String): SongEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(song: SongEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: SongEntity)

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE id = :songId")
    suspend fun updateFavorite(songId: String, isFavorite: Boolean)

    @Query("SELECT * FROM songs WHERE isFavorite = 1 ORDER BY addedAt DESC")
    suspend fun getFavoritesSnapshot(): List<SongEntity>

    @Query("UPDATE songs SET isDownloaded = :isDownloaded WHERE id = :songId")
    suspend fun updateDownloaded(songId: String, isDownloaded: Boolean)
}

@Dao
interface PlaylistDao {
    @Transaction
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylistsWithSongs(): Flow<List<PlaylistWithSongs>>

    @Transaction
    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId LIMIT 1")
    fun observePlaylistById(playlistId: Long): Flow<PlaylistWithSongs?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Transaction
    @Query("SELECT * FROM playlists WHERE playlistId = :playlistId LIMIT 1")
    suspend fun getPlaylistWithSongsById(playlistId: Long): PlaylistWithSongs?

    @Query("UPDATE playlists SET name = :name, description = :description, isPublic = :isPublic WHERE playlistId = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, description: String, isPublic: Boolean)

    @Query("UPDATE playlists SET isPublic = :isPublic WHERE playlistId = :playlistId")
    suspend fun setPlaylistPublic(playlistId: Long, isPublic: Boolean)

    @Query("UPDATE playlists SET coverUrl = :coverUrl WHERE playlistId = :playlistId")
    suspend fun updateCover(playlistId: Long, coverUrl: String?)

    @Query("DELETE FROM playlists WHERE playlistId = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSongToPlaylist(crossRef: PlaylistSongCrossRef)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: String)

    @Transaction
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getPlaylistsWithSongsSnapshot(): List<PlaylistWithSongs>

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun getSongCount(playlistId: Long): Int
}

@Dao
interface HistoryDao {
    @Transaction
    @Query("SELECT * FROM play_history ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int = 50): Flow<List<HistoryWithSong>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: PlayHistoryEntity)

    @Query("DELETE FROM play_history WHERE songId = :songId")
    suspend fun deleteEntriesForSong(songId: String)

    @Transaction
    suspend fun replaceSongHistory(songId: String, playedAt: Long = System.currentTimeMillis()) {
        deleteEntriesForSong(songId)
        insertHistory(PlayHistoryEntity(songId = songId, playedAt = playedAt))
    }

    @Transaction
    @Query("SELECT * FROM play_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun getRecentHistorySnapshot(limit: Int = 500): List<HistoryWithSong>

    @Query("SELECT COUNT(*) FROM play_history")
    suspend fun getHistoryCount(): Int

    @Query("DELETE FROM play_history")
    suspend fun clearHistory()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 15")
    fun observeRecentSearches(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuery(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteQuery(query: String)

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 100")
    suspend fun getAllSearchesSnapshot(): List<SearchHistoryEntity>

    @Query("SELECT COUNT(*) FROM search_history")
    suspend fun getSearchCount(): Int

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}

@Dao
interface ListeningStatsDao {
    @Query("SELECT * FROM listening_sessions ORDER BY playedAt DESC")
    fun observeAllSessions(): Flow<List<ListeningSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ListeningSessionEntity)

    @Query("SELECT * FROM listening_sessions ORDER BY playedAt DESC LIMIT :limit")
    suspend fun getAllSessionsSnapshot(limit: Int = 2000): List<ListeningSessionEntity>

    @Query("DELETE FROM listening_sessions")
    suspend fun clearStats()
}
