package com.neekhar.jellyfinprojectortv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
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
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val cacheDir: File = application.cacheDir

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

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
            .build()
    }
}
