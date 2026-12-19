package io.github.silverbullet522.diica

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.silverbullet522.diica.data.Api
import io.github.silverbullet522.diica.download.Downloader
import io.github.silverbullet522.diica.ui.DrawStore
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

const val DOWNLOAD_CHANNEL = "downloads"

/** Process-wide services shared by the screens and the download worker. */
object AppGraph {
    lateinit var app: Application
        private set

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    val api: Api by lazy { Api(http) }
    internal val drawStore by lazy { DrawStore(app) }
    val downloader: Downloader by lazy { Downloader(http, api) }

    private val prefs get() = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The folder tree the user picked for downloads, if its permission is still held. */
    var saveTree: Uri?
        get() {
            val uri = prefs.getString("save_tree", null)?.let(Uri::parse) ?: return null
            val granted = app.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
            return uri.takeIf { granted }
        }
        set(value) = prefs.edit { putString("save_tree", value?.toString()) }

    fun init(application: Application) {
        app = application
    }
}

class DiiCaApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(DOWNLOAD_CHANNEL, "下载", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { AppGraph.http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("images").toOkioPath())
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}
