package com.android.serveeasyops.di

import android.content.Context
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.remote.ApiFailureInterceptor
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.MockApiInterceptor
import com.android.serveeasyops.data.remote.SessionAuthInterceptor
import com.android.serveeasyops.telemetry.AppTelemetry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(
        @ApplicationContext context: Context,
        sessionAuth: SessionAuthInterceptor,
        clock: Clock,
    ): OkHttpClient =
        OkHttpClient.Builder().apply {
            addInterceptor(sessionAuth)
            if (BuildConfig.TELEMETRY_ENABLED) {
                val variant = BuildConfig.FLAVOR + BuildConfig.BUILD_TYPE.replaceFirstChar(Char::uppercaseChar)
                addInterceptor(ApiFailureInterceptor(variant, AppTelemetry::apiFailure))
            }
            if (BuildConfig.USE_MOCK_API) {
                addInterceptor(MockApiInterceptor(context, clock))
            }
        }.build()

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    @Provides
    @Singleton
    fun provideApiService(retrofit: Retrofit): ApiService = retrofit.create(ApiService::class.java)
}
