package io.github.gzimbra.searchmaster.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        BookmarkFolderEntity::class,
        VisitEntity::class,
        LoginEntity::class,
        DownloadEntity::class
    ],
    version = 3
)
abstract class SearchMasterDatabase : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao
    abstract fun bookmarkFolders(): BookmarkFolderDao
    abstract fun bookmarkFolderOps(): BookmarkFolderOpsDao
    abstract fun history(): HistoryDao
    abstract fun logins(): LoginDao
    abstract fun downloads(): DownloadDao

    companion object {
        /** Fora do backup (data_extraction_rules.xml): a chave do Keystore não migra junto. */
        fun create(context: Context): SearchMasterDatabase =
            Room.databaseBuilder(context.applicationContext, SearchMasterDatabase::class.java, "searchmaster.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        /** v2: pastas da barra de favoritos. Só cria tabela; nenhum dado muda. */
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bookmark_folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL COLLATE NOCASE, `created_at` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_bookmark_folders_name` ON `bookmark_folders` (`name`)"
                )
            }
        }

        /** v3: histórico de downloads. Só cria tabela. */
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `downloads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`url` TEXT NOT NULL, `file_name` TEXT NOT NULL, `mime_type` TEXT NOT NULL, " +
                        "`file_uri` TEXT NOT NULL, `total_bytes` INTEGER NOT NULL, " +
                        "`downloaded_bytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `error` TEXT, " +
                        "`started_at` INTEGER NOT NULL, `finished_at` INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_started_at` ON `downloads` (`started_at`)")
            }
        }
    }
}
