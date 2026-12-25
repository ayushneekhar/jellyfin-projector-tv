package com.neekhar.jellyfinprojectortv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import okio.Path.Companion.toOkioPath
import com.neekhar.jellyfinprojectortv.core.ui.IdleTracker
import com.neekhar.jellyfinprojectortv.core.update.ApkUpdater
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayManager
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val cacheDir: File = application.cacheDir

    private val sharedConnectionPool: ConnectionPool = ConnectionPool(
        maxIdleConnections = 12,
        keepAliveDuration = 5,
        timeUnit = TimeUnit.MINUTES,
    )

    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 20
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .dispatcher(sharedDispatcher)
        .cache(Cache(File(application.cacheDir, "http_cache"), 15L * 1024L * 1024L))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Dedicated streaming OkHttpClient for ExoPlayer Direct Play & HLS:
     * shares the warm connection pool & dispatcher with API calls, disables disk caching
     * for multi-GB media streams, and clears callTimeout so long movies never hit a call deadline.
     */
    val mediaStreamingClient: OkHttpClient = okHttpClient.newBuilder()
        .cache(null)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun evictIdleConnections() {
        runCatching { sharedConnectionPool.evictAll() }
    }

    val sessionStore: SessionStore = SessionStore(application)
    val apkUpdater: ApkUpdater = ApkUpdater(application, okHttpClient)
    val idleTracker: IdleTracker = IdleTracker()
    val jellyfinApi: JellyfinApiClient = JellyfinApiClient(okHttpClient)
    val pcApiSubsyncClient: PcApiSubsyncClient = PcApiSubsyncClient(okHttpClient)
    val trailerResolver: TrailerResolver = TrailerResolver(
        jellyfinApi = jellyfinApi,
        baseOkHttpClient = okHttpClient,
    )
    val syncPlayClient: SyncPlayClient = SyncPlayClient(
        jellyfinApi = jellyfinApi,
        baseOkHttpClient = okHttpClient,
        scope = appScope,
    )
    val syncPlayManager: SyncPlayManager = SyncPlayManager(
        scope = appScope,
        jellyfinApi = jellyfinApi,
        client = syncPlayClient,
    )
}

class JellyfinTvApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.okHttpClient }))
            }
            // Lean memory cache for 1.78 GB RAM devices (Lumio Arc 7) — avoids GC pauses and OOM
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.14)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache").toOkioPath())
                    .maxSizeBytes(48L * 1024L * 1024L)
                    .build()
            }
            // Decode opaque posters/backdrops as RGB_565 (50% less RAM & Mali-G52 texture upload)
            // while automatically preserving ARGB_8888 alpha for transparent ClearLogo PNGs.
            .allowRgb565(true)
            // Avoid redundant GPU alpha-blending passes during rapid D-pad scrolling.
            .crossfade(false)
            .build()
    }
}
