package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities =
    [
      DownloadRecordEntity::class,
      PlaylistEntity::class,
      PlaylistItemEntity::class,
      UsageEventEntity::class,
    ],
  version = 7,
  exportSchema = false,
)
abstract class AchouriusDatabase : RoomDatabase() {
  abstract fun downloadRecordDao(): DownloadRecordDao

  abstract fun playlistDao(): PlaylistDao

  abstract fun usageStatsDao(): UsageStatsDao

  companion object {
    const val DB_NAME = "achourius_downloader.db"
    const val CURRENT_SCHEMA_VERSION = 7

    /**
     * Controlled non-destructive migration from v1 to v2. Adds playlists & playlist_items tables
     * without touching any existing download_records rows.
     */
    val MIGRATION_1_2: Migration =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlists` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `name` TEXT NOT NULL,
              `description` TEXT,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_playlists_name` ON `playlists` (`name`)"
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlist_items` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `playlistId` INTEGER NOT NULL,
              `recordId` INTEGER NOT NULL,
              `position` INTEGER NOT NULL,
              `addedAt` INTEGER NOT NULL,
              FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
              FOREIGN KEY(`recordId`) REFERENCES `download_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_playlist_items_playlistId_recordId` ON `playlist_items` (`playlistId`, `recordId`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_playlist_items_recordId` ON `playlist_items` (`recordId`)"
          )
        }
      }

    /**
     * Controlled non-destructive migration from v2 to v3. Adds optional description and
     * publishedAt columns without altering existing records, links, or playlists.
     */
    val MIGRATION_2_3: Migration =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `download_records` ADD COLUMN `description` TEXT")
          db.execSQL("ALTER TABLE `download_records` ADD COLUMN `publishedAt` TEXT")
        }
      }

    /**
     * Controlled non-destructive migration from v3 to v4. Adds priority, sortOrder (backfilled from
     * existing reverse chronological order), and localFileDeleted without touching user data.
     */
    val MIGRATION_3_4: Migration =
      object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `priority` INTEGER NOT NULL DEFAULT 1"
          )
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0"
          )
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `localFileDeleted` INTEGER NOT NULL DEFAULT 0"
          )
          db.execSQL("UPDATE `download_records` SET `sortOrder` = -`updatedAt`")
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_download_records_sortOrder` ON `download_records` (`sortOrder`)"
          )
        }
      }

    /**
     * Controlled non-destructive migration from v4 to v5. Adds playback resume position, duration,
     * speed, and external subtitle URI columns without touching user data.
     */
    val MIGRATION_4_5: Migration =
      object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `lastPlaybackPositionMs` INTEGER NOT NULL DEFAULT 0"
          )
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `lastDurationMs` INTEGER NOT NULL DEFAULT 0"
          )
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `lastPlaybackSpeed` REAL NOT NULL DEFAULT 1.0"
          )
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `externalSubtitleUri` TEXT"
          )
        }
      }

    /**
     * Controlled non-destructive migration from v5 to v6. Extends playlists for custom collections,
     * folders, categories, and accent colors, and adds the usage_events analytics table without
     * altering any existing user links, playlists, or playback progress.
     */
    val MIGRATION_5_6: Migration =
      object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            "ALTER TABLE `playlists` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'PLAYLIST'"
          )
          db.execSQL(
            "ALTER TABLE `playlists` ADD COLUMN `parentFolderId` INTEGER"
          )
          db.execSQL(
            "ALTER TABLE `playlists` ADD COLUMN `categoryTag` TEXT"
          )
          db.execSQL(
            "ALTER TABLE `playlists` ADD COLUMN `colorHex` INTEGER NOT NULL DEFAULT 4294942275"
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `usage_events` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `eventType` TEXT NOT NULL,
              `platform` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `bytesTransferred` INTEGER NOT NULL DEFAULT 0,
              `durationMs` INTEGER NOT NULL DEFAULT 0,
              `wasWifi` INTEGER NOT NULL DEFAULT 1,
              `timestampMs` INTEGER NOT NULL
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_usage_events_timestampMs` ON `usage_events` (`timestampMs`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_usage_events_eventType` ON `usage_events` (`eventType`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_usage_events_platform` ON `usage_events` (`platform`)"
          )
        }
      }

    /**
     * Controlled non-destructive migration from v6 to v7. Adds the `isFavorite` column (default 0)
     * and its lookup index without dropping or recreating `download_records`, preserving every
     * record, ID, metadata field, status, thumbnail, playlist relation, and analytics event.
     */
    val MIGRATION_6_7: Migration =
      object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            "ALTER TABLE `download_records` ADD COLUMN `isFavorite` INTEGER NOT NULL DEFAULT 0"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_download_records_isFavorite` ON `download_records` (`isFavorite`)"
          )
        }
      }

    /**
     * Explicit controlled migration list. Never use fallbackToDestructiveMigration(), so user
     * history, failed links, playlists, collections, favorites, and stats are never wiped on upgrades.
     */
    val ALL_MIGRATIONS: Array<Migration> =
      arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
      )

    @Volatile private var INSTANCE: AchouriusDatabase? = null

    fun getInstance(context: Context): AchouriusDatabase {
      return INSTANCE
        ?: synchronized(this) {
          INSTANCE
            ?: run {
              val appContext = context.applicationContext
              // Before opening Room and applying any migration on real data, run automatic
              // pre-update snapshot + sandbox migration verification on a copy.
              val preflight = DataVaultManager(appContext).prepareAndVerifyBeforeDatabaseOpen()
              if (!preflight.migrationSafeToProceed) {
                throw IllegalStateException(
                  preflight.message
                    ?: "Échec de vérification de migration sur copie : base originale préservée intacte."
                )
              }
              Room.databaseBuilder(
                  appContext,
                  AchouriusDatabase::class.java,
                  DB_NAME,
                )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
                .also { INSTANCE = it }
            }
        }
    }
  }
}
