package com.fshake.mapboard.data.di

import android.content.Context
import androidx.core.net.toUri
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.data.export.ExportRepositoryImpl
import com.fshake.mapboard.data.basemap.FileTileCache
import com.fshake.mapboard.data.basemap.TileFetcher
import com.fshake.mapboard.data.basemap.TileRepositoryImpl
import com.fshake.mapboard.data.basemap.XyzTiledLayerFactory
import com.fshake.mapboard.data.basemap.BasemapCatalog
import com.fshake.mapboard.data.basemap.BasemapRepositoryImpl
import com.fshake.mapboard.data.features.FeatureRepositoryImpl
import com.fshake.mapboard.data.ftpserver.FtpServerRepositoryImpl
import com.fshake.mapboard.data.ftpserver.FtpsServerFactory
import com.fshake.mapboard.data.ftpserver.MinaFtpsServer
import com.fshake.mapboard.data.inbox.InboxRepositoryImpl
import com.fshake.mapboard.data.location.AndroidBarometerSource
import com.fshake.mapboard.data.location.AndroidGnssMonitor
import com.fshake.mapboard.data.location.AndroidLocationSource
import com.fshake.mapboard.data.location.GmsAvailability
import com.fshake.mapboard.data.location.GmsFusedLocationSource
import com.fshake.mapboard.data.location.GooglePlayServicesAvailability
import com.fshake.mapboard.data.location.SwitchableLocationSource
import com.fshake.mapboard.data.map.EsriStyleFactory
import com.fshake.mapboard.data.map.EditRepositoryImpl
import com.fshake.mapboard.data.map.MapRepositoryImpl
import com.fshake.mapboard.data.map.MapRuntime
import com.fshake.mapboard.data.project.ContentSource
import com.fshake.mapboard.data.project.LocalProjectRepository
import com.fshake.mapboard.data.project.MbmpkgImporter
import com.fshake.mapboard.data.project.ProjectPaths
import com.fshake.mapboard.data.settings.SettingsRepositoryImpl
import com.fshake.mapboard.data.settings.SettingsStore
import com.fshake.mapboard.data.track.TrackPaths
import com.fshake.mapboard.data.track.TrackRepositoryImpl
import com.fshake.mapboard.data.track.TrackStoreImpl
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.repo.BarometerSource
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.EditRepository
import com.fshake.mapboard.domain.repo.FeatureRepository
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.GnssMonitor
import com.fshake.mapboard.domain.repo.ExportRepository
import com.fshake.mapboard.domain.repo.InboxRepository
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.ProjectRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TileRepository
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackStore
import dagger.Module
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * “应用自己的三路 `LocationManager` 实现”这条绑定。
 *
 * 与 [GmsSource] 用来区分两条同类型绑定；只有 `SwitchableLocationSource` 会用到它们。
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LocationManagerSource

/** “Google Play 服务融合定位”这条绑定。见 [LocationManagerSource]。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class GmsSource

/**
 * 数据层的 Hilt 装配。
 *
 * 这里的每个 `@Provides` 都在补“构造参数不是另一个注入类型”的那一环：
 * 文件路径、OkHttp、SAF 打开器。仓储与运行时本身用 `@Inject` 构造，不在这里手写。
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

    @Provides
    @Singleton
    fun provideProjectPaths(appFiles: AppFiles): ProjectPaths = ProjectPaths(appFiles).apply {
        ensure()
        cleanupImportTmp()
    }

    @Provides
    @Singleton
    fun provideExportRepository(
        @ApplicationContext context: Context,
        runtime: MapRuntime,
        paths: ProjectPaths,
    ): ExportRepository = ExportRepositoryImpl(
        runtime = runtime,
        exportsDir = File(context.filesDir, "exports").apply { mkdirs() },
        paths = paths,
    )

    @Provides
    @Singleton
    fun provideSettingsStore(paths: ProjectPaths): SettingsStore = SettingsStore(paths.settingsFile)

    /**
     * 轨迹库与 GPX 的目录（A4）。
     *
     * 只给根目录，`tracks` 子目录由 [TrackPaths] 自己拼：库文件与 GPX 必须落在同一个
     * `files/tracks` 下，路径规则只留一处，免得诊断页和写文件各拼一条。
     */
    @Provides
    @Singleton
    fun provideTrackPaths(appFiles: AppFiles): TrackPaths = TrackPaths(appFiles.filesDir)

    @Provides
    @Singleton
    fun provideContentSource(@ApplicationContext context: Context): ContentSource = ContentSource { uri ->
        runCatching { context.contentResolver.openInputStream(uri.toUri()) }
            .getOrNull()
    }

    @Provides
    @Singleton
    fun provideTileCache(@ApplicationContext context: Context): FileTileCache =
        FileTileCache(File(context.cacheDir, "tiles"))

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideTileFetcher(client: OkHttpClient): TileFetcher =
        TileFetcher(client, "MapBoard-Android")

    // ---- 接口绑定（显式 provide，避免再拆一个 abstract module） ----

    @Provides
    @Singleton
    fun provideProjectRepository(impl: LocalProjectRepository): ProjectRepository = impl

    @Provides
    @Singleton
    fun provideMapRepository(impl: MapRepositoryImpl): MapRepository = impl

    @Provides
    @Singleton
    fun provideFeatureRepository(impl: FeatureRepositoryImpl): FeatureRepository = impl

    @Provides
    @Singleton
    fun provideEditRepository(impl: EditRepositoryImpl): EditRepository = impl

    @Provides
    @Singleton
    fun provideTileRepository(impl: TileRepositoryImpl): TileRepository = impl

    @Provides
    @Singleton
    fun provideSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository = impl

    @Provides
    @Singleton
    fun provideBasemapRepository(impl: BasemapRepositoryImpl): BasemapRepository = impl

    // ---- 轨迹（A4）：库、采样源、编排 ----
    // TrackDb / TrackStoreImpl / GpxFileWriter / TrackRepositoryImpl / AndroidLocationSource
    // 都用 @Inject 构造，这里只把接口绑到实现上（含 TrackStore 的注入点：编排只认接口）。

    @Provides
    @Singleton
    fun provideTrackStore(impl: TrackStoreImpl): TrackStore = impl

    @Provides
    @Singleton
    fun provideGmsAvailability(impl: GooglePlayServicesAvailability): GmsAvailability = impl

    @Provides
    @Singleton
    @LocationManagerSource
    fun provideLocationManagerSource(impl: AndroidLocationSource): LocationSource = impl

    @Provides
    @Singleton
    @GmsSource
    fun provideGmsSource(impl: GmsFusedLocationSource): LocationSource = impl

    /**
     * 对外只暴露这一个 [LocationSource]：记录、蓝点、权限流程拿到的都是“按开关选好的那条”。
     *
     * 上面两条带限定符的绑定只服务于它——两条实现类型相同，没有限定符 Hilt 无法区分。
     */
    @Provides
    @Singleton
    fun provideLocationSource(impl: SwitchableLocationSource): LocationSource = impl

    @Provides
    @Singleton
    fun provideTrackRepository(impl: TrackRepositoryImpl): TrackRepository = impl

    // ---- 传感器（A4.1）：气压与 GNSS 状态，都只在记录期间被订阅 ----

    @Provides
    @Singleton
    fun provideBarometerSource(impl: AndroidBarometerSource): BarometerSource = impl

    @Provides
    @Singleton
    fun provideGnssMonitor(impl: AndroidGnssMonitor): GnssMonitor = impl

    // ---- 文件通道（A3）：收件箱与 FTP 状态机 ----

    @Provides
    @Singleton
    fun provideFtpsServerFactory(): FtpsServerFactory = FtpsServerFactory { MinaFtpsServer(it) }

    @Provides
    @Singleton
    fun provideFtpServerRepository(impl: FtpServerRepositoryImpl): FtpServerRepository = impl

    @Provides
    @Singleton
    fun provideInboxRepository(impl: InboxRepositoryImpl): InboxRepository = impl
}

