package com.calendarsync.app.di

import android.content.Context
import androidx.room.Room
import com.calendarsync.app.data.local.db.CalendarSyncDatabase
import com.calendarsync.app.data.local.db.dao.CalendarMappingDao
import com.calendarsync.app.data.local.db.dao.SyncLogDao
import com.calendarsync.app.data.local.db.dao.SyncedEventDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CalendarSyncDatabase =
        Room.databaseBuilder(
            context,
            CalendarSyncDatabase::class.java,
            CalendarSyncDatabase.DATABASE_NAME,
        ).build()

    @Provides
    fun provideCalendarMappingDao(db: CalendarSyncDatabase): CalendarMappingDao =
        db.calendarMappingDao()

    @Provides
    fun provideSyncedEventDao(db: CalendarSyncDatabase): SyncedEventDao =
        db.syncedEventDao()

    @Provides
    fun provideSyncLogDao(db: CalendarSyncDatabase): SyncLogDao =
        db.syncLogDao()
}
