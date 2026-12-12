package com.example.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.JHMusicDatabase
import com.example.data.local.HistoryDao
import com.example.data.local.PlaylistDao
import com.example.data.local.SongDao
import com.example.data.lyrics.LrcLibApi
import com.example.data.remote.NewPipeStreamExtractor
import com.example.player.JHMusicDataSourceFactory
import com.example.security.SecureEndpointVault
import com.example.security.SecureNetworkConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return SecureNetworkConfig.applyHardening(
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true),
        ).build()
    }

    @Provides
    @Singleton
    fun provideMoshi(): Moshi {
        return Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    @Provides
    @Singleton
    fun provideLrcLibApi(
        okHttpClient: OkHttpClient,
        moshi: Moshi,
    ): LrcLibApi {
        return Retrofit.Builder()
            .baseUrl(SecureEndpointVault.lrclibBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(LrcLibApi::class.java)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE playlists ADD COLUMN isPublic INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `listening_sessions` (
                    `sessionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `songId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    `thumbnailUrl` TEXT,
                    `listenedMs` INTEGER NOT NULL,
                    `playedAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_listening_sessions_playedAt` ON `listening_sessions` (`playedAt`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_listening_sessions_songId` ON `listening_sessions` (`songId`)",
            )
        }
    }

    @Provides
    @Singleton
    fun provideJHMusicDatabase(
        @ApplicationContext context: Context,
    ): JHMusicDatabase {
        return Room.databaseBuilder(
            context,
            JHMusicDatabase::class.java,
            "jhmusic_music.db",
        ).addMigrations(MIGRATION_2_3, MIGRATION_3_4)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    @Provides
    fun provideSongDao(db: JHMusicDatabase): SongDao = db.songDao()

    @Provides
    fun providePlaylistDao(db: JHMusicDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun provideHistoryDao(db: JHMusicDatabase): HistoryDao = db.historyDao()

    @Provides
    fun provideSearchHistoryDao(db: JHMusicDatabase): com.example.data.local.SearchHistoryDao =
        db.searchHistoryDao()

    @Provides
    fun provideListeningStatsDao(db: JHMusicDatabase): com.example.data.local.ListeningStatsDao =
        db.listeningStatsDao()
}

@OptIn(UnstableApi::class)
@Module
@InstallIn(SingletonComponent::class)
object PlayerModule {

    private const val MAX_AUDIO_CACHE_BYTES = 512L * 1024L * 1024L // 512 MB offline/stream cache

    @Provides
    @Singleton
    fun provideMedia3DatabaseProvider(
        @ApplicationContext context: Context,
    ): DatabaseProvider = StandaloneDatabaseProvider(context)

    @Provides
    @Singleton
    fun provideAudioCache(
        @ApplicationContext context: Context,
        databaseProvider: DatabaseProvider,
    ): Cache {
        val cacheDir = File(context.filesDir, "jhmusic_audio_cache")
        return try {
            SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(MAX_AUDIO_CACHE_BYTES),
                databaseProvider,
            )
        } catch (_: Throwable) {
            // Self-heal corrupted cache index/span files (Android "Clear Cache" does not touch filesDir)
            runCatching { cacheDir.deleteRecursively() }
            val fallbackDir = File(context.cacheDir, "jhmusic_audio_cache_recovered").apply { mkdirs() }
            runCatching {
                cacheDir.mkdirs()
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(MAX_AUDIO_CACHE_BYTES),
                    databaseProvider,
                )
            }.getOrElse {
                SimpleCache(
                    fallbackDir,
                    LeastRecentlyUsedCacheEvictor(MAX_AUDIO_CACHE_BYTES),
                    databaseProvider,
                )
            }
        }
    }

    @Provides
    @Singleton
    fun provideUpstreamDataSourceFactory(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
        streamExtractor: NewPipeStreamExtractor,
    ): DataSource.Factory {
        return JHMusicDataSourceFactory.createUpstreamResolvingFactory(
            context = context,
            okHttpClient = okHttpClient,
            streamExtractor = streamExtractor,
        )
    }

    @Provides
    @Singleton
    fun provideCacheDataSourceFactory(
        cache: Cache,
        upstreamFactory: DataSource.Factory,
    ): CacheDataSource.Factory {
        return JHMusicDataSourceFactory.createCacheDataSourceFactory(
            cache = cache,
            upstreamFactory = upstreamFactory,
        )
    }

    @Provides
    @Singleton
    fun provideDownloadManager(
        @ApplicationContext context: Context,
        databaseProvider: DatabaseProvider,
        cache: Cache,
        upstreamFactory: DataSource.Factory,
    ): DownloadManager {
        return DownloadManager(
            context,
            databaseProvider,
            cache,
            upstreamFactory,
            Executors.newFixedThreadPool(3),
        ).apply {
            maxParallelDownloads = 2
        }
    }
}
