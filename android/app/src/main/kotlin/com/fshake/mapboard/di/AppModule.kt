package com.fshake.mapboard.di

import com.fshake.mapboard.BuildConfig
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.data.ftpserver.FtpServiceLauncher
import com.fshake.mapboard.data.track.TrackServiceLauncher
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.logging.CrashReporter
import com.fshake.mapboard.logging.FileLogTree
import com.fshake.mapboard.logging.LogFiles
import com.fshake.mapboard.service.AndroidFtpServiceLauncher
import com.fshake.mapboard.service.AndroidTrackServiceLauncher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 应用层的 Hilt 装配：构建信息、日志与崩溃处理。
 *
 * 这些对象都在进程内单例化：日志文件与崩溃文件各自只能有一份写入方。
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideBuildInfo(): BuildInfo = BuildInfo(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        applicationId = BuildConfig.APPLICATION_ID,
        buildType = BuildConfig.BUILD_TYPE,
        isDebug = BuildConfig.DEBUG,
    )

    @Provides
    @Singleton
    fun provideLogFiles(appFiles: AppFiles): LogFiles = LogFiles(appFiles.logs)

    @Provides
    @Singleton
    fun provideFileLogTree(logFiles: LogFiles): FileLogTree = FileLogTree(logFiles)

    @Provides
    @Singleton
    fun provideCrashReportStore(appFiles: AppFiles): CrashReportStore = CrashReportStore(appFiles.crash)

    @Provides
    @Singleton
    fun provideCrashReporter(
        logFiles: LogFiles,
        crashReportStore: CrashReportStore,
        buildInfo: BuildInfo,
    ): CrashReporter = CrashReporter(logFiles, crashReportStore, buildInfo)

    // 前台服务的实现只能放在 app 层（要碰 Service 与 Intent），:data 只认这个接口
    @Provides
    @Singleton
    fun provideFtpServiceLauncher(impl: AndroidFtpServiceLauncher): FtpServiceLauncher = impl

    @Provides
    @Singleton
    fun provideTrackServiceLauncher(impl: AndroidTrackServiceLauncher): TrackServiceLauncher = impl
}
