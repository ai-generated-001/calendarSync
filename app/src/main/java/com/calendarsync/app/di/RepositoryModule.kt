package com.calendarsync.app.di

import com.calendarsync.app.data.repository.AuthRepositoryImpl
import com.calendarsync.app.data.repository.MappingRepositoryImpl
import com.calendarsync.app.data.repository.SyncLogRepositoryImpl
import com.calendarsync.app.domain.repository.AuthRepository
import com.calendarsync.app.domain.repository.MappingRepository
import com.calendarsync.app.domain.repository.SyncLogRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindMappingRepository(impl: MappingRepositoryImpl): MappingRepository

    @Binds
    @Singleton
    abstract fun bindSyncLogRepository(impl: SyncLogRepositoryImpl): SyncLogRepository

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository
}
