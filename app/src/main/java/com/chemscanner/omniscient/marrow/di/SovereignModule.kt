package com.chemscanner.omniscient.marrow.di

import android.content.Context
import androidx.room.Room
import com.chemscanner.omniscient.marrow.data.MarrowDatabase
import com.chemscanner.omniscient.marrow.data.dao.BlockchainDao
import com.chemscanner.omniscient.marrow.data.dao.SystemEventDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SovereignModule {

    /**
     * ULTRA-SECURE: Database-ul rulează acum EXCLUSIV în RAM.
     * Nu se scrie nimic pe disk. La închiderea aplicației, tot istoricul dispare.
     */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MarrowDatabase {
        return Room.inMemoryDatabaseBuilder(
            context,
            MarrowDatabase::class.java
        ).build()
    }

    @Provides
    fun provideSystemEventDao(db: MarrowDatabase): SystemEventDao = db.systemEventDao()

    @Provides
    fun provideBlockchainDao(db: MarrowDatabase): BlockchainDao = db.blockchainDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
