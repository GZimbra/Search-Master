package io.github.gzimbra.searchmaster.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [BookmarkEntity::class, VisitEntity::class, LoginEntity::class], version = 1)
abstract class SearchMasterDatabase : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao
    abstract fun history(): HistoryDao
    abstract fun logins(): LoginDao

    companion object {
        /** Fora do backup (data_extraction_rules.xml): a chave do Keystore não migra junto. */
        fun create(context: Context): SearchMasterDatabase =
            Room.databaseBuilder(context.applicationContext, SearchMasterDatabase::class.java, "searchmaster.db")
                .build()
    }
}
