package io.github.gzimbra.searchmaster.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [BookmarkEntity::class, BookmarkFolderEntity::class, VisitEntity::class, LoginEntity::class],
    version = 2
)
abstract class SearchMasterDatabase : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao
    abstract fun bookmarkFolders(): BookmarkFolderDao
    abstract fun bookmarkFolderOps(): BookmarkFolderOpsDao
    abstract fun history(): HistoryDao
    abstract fun logins(): LoginDao

    companion object {
        /** Fora do backup (data_extraction_rules.xml): a chave do Keystore não migra junto. */
        fun create(context: Context): SearchMasterDatabase =
            Room.databaseBuilder(context.applicationContext, SearchMasterDatabase::class.java, "searchmaster.db")
                .addMigrations(MIGRATION_1_2)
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
    }
}
