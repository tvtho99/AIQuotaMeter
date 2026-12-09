package com.kmnexus.quotameter.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.kmnexus.quotameter.data.local.dao.AlertStateDao
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.local.dao.RefreshAttemptDao
import com.kmnexus.quotameter.data.local.entity.AlertStateEntity
import com.kmnexus.quotameter.data.local.entity.ProviderAccountEntity
import com.kmnexus.quotameter.data.local.entity.QuotaSnapshotEntity
import com.kmnexus.quotameter.data.local.entity.RefreshAttemptEntity

const val QUOTAMETER_DB_SCHEMA_VERSION = 1

@Database(
    entities = [
        ProviderAccountEntity::class,
        QuotaSnapshotEntity::class,
        RefreshAttemptEntity::class,
        AlertStateEntity::class,
    ],
    version = QUOTAMETER_DB_SCHEMA_VERSION,
    exportSchema = true,
)
abstract class QuotaMeterDatabase : RoomDatabase() {
    abstract fun providerAccountDao(): ProviderAccountDao

    abstract fun quotaSnapshotDao(): QuotaSnapshotDao

    abstract fun refreshAttemptDao(): RefreshAttemptDao

    abstract fun alertStateDao(): AlertStateDao

    companion object {
        const val DATABASE_NAME = "quotameter.db"
    }
}
