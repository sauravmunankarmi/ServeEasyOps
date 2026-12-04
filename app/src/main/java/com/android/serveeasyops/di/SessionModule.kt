package com.android.serveeasyops.di

import com.android.serveeasyops.data.local.KeystoreSessionStorage
import com.android.serveeasyops.data.local.SessionStorage
import com.android.serveeasyops.data.repository.DefaultSessionRepository
import com.android.serveeasyops.data.repository.SessionRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface SessionModule {
    @Binds
    fun bindSessionStorage(implementation: KeystoreSessionStorage): SessionStorage

    @Binds
    fun bindSessionRepository(implementation: DefaultSessionRepository): SessionRepository
}
