package com.calendarsync.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.calendarsync.app.data.local.db.dao.CalendarMappingDao
import com.calendarsync.app.data.local.db.dao.SyncLogDao
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import com.calendarsync.app.data.local.db.entity.CalendarMappingEntity
import com.calendarsync.app.data.local.db.entity.SyncLogEntity
import com.calendarsync.app.data.local.db.entity.SyncedEventEntity

@Database(
    entities = [
        CalendarMappingEntity::class,
        SyncedEventEntity::class,
        SyncLogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class CalendarSyncDatabase : RoomDatabase() {
    abstract fun calendarMappingDao(): CalendarMappingDao
    abstract fun syncedEventDao(): SyncedEventDao
    abstract fun syncLogDao(): SyncLogDao

    companion object {
        const val DATABASE_NAME = "calendar_sync.db"
    }
}
