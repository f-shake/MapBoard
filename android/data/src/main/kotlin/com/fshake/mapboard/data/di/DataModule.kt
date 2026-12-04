package com.fshake.mapboard.data.di

import android.content.Context
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.AppDispatchers
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 数据层的 Hilt 装配。
 *
 * 只提供目录策略与调度器：A1 的 :data 不碰 Esri、不碰工程数据，仓储在 A2 再进来。
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun provideAppFiles(@ApplicationContext context: Context): AppFiles =
        AppFiles(context).apply { ensureDirectories() }

    @Provides
    @Singleton
    fun provideAppDispatchers(): AppDispatchers = AppDispatchers()
}
