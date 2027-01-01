package com.moviznow.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.moviznow.app.data.billing.PlayBillingManager
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.context.SettingsManager
import com.moviznow.app.data.context.ThemeManager
import com.moviznow.app.data.repository.CatalogRepository
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.data.repository.ImdbRatingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MovizNowApp : Application(), ImageLoaderFactory {

    lateinit var catalogRepository: CatalogRepository
        private set

    lateinit var firestoreRepository: FirestoreRepository
        private set

    lateinit var themeManager: ThemeManager
        private set

    lateinit var settingsManager: SettingsManager
        private set

    lateinit var languageManager: LanguageManager
        private set

    lateinit var playBillingManager: PlayBillingManager
        private set

    override fun onCreate() {
        super.onCreate()

        // 1. Initialize Firebase with project config fallback
        if (FirebaseApp.getApps(this).isEmpty()) {
            try {
                val options = FirebaseOptions.Builder()
                    .setProjectId("app-moviznow")
                    .setApplicationId("1:460140141169:android:b29132a30b125b3c7799d0")
                    .setApiKey("AIzaSyAZt887DeAPutbFoCYvjn2rYpsErcpjRA8")
                    .setStorageBucket("app-moviznow.firebasestorage.app")
                    .setGcmSenderId("460140141169")
                    .build()
                FirebaseApp.initializeApp(this, options)
            } catch (e: Exception) {
                FirebaseApp.initializeApp(this)
            }
        }

        // Initialize Firebase Analytics (GA4 Android stream under app-moviznow)
        com.moviznow.app.data.util.AnalyticsHelper.init(this)

        // Configure Firestore cache
        try {
            val firestore = FirebaseFirestore.getInstance(FirebaseApp.getInstance(), "moviznow-app")
            val settings = FirebaseFirestoreSettings.Builder()
                .setPersistenceEnabled(true)
                .build()
            firestore.firestoreSettings = settings
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 2. Instantiate Repositories & Contexts
        catalogRepository = CatalogRepository(this)
        firestoreRepository = FirestoreRepository(this)
        themeManager = ThemeManager(this)
        settingsManager = SettingsManager(this)
        languageManager = LanguageManager(this)
        playBillingManager = PlayBillingManager(this).also {
            it.startConnectionAndLoad()
        }

        // 3. Pre-warm IMDb rating memory cache off the UI thread
        Thread {
            ImdbRatingRepository.preloadCache(this)
        }.start()

        // 4. Sync launcher icon with current device Light/Dark theme
        syncLauncherIconWithDeviceTheme(resources.configuration)

        // 5. Schedule background 10-hour auto refresh/sync job
        com.moviznow.app.data.service.MovizBackgroundSyncJobService.schedulePeriodic10HourSync(this)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        syncLauncherIconWithDeviceTheme(newConfig)
    }

    private fun syncLauncherIconWithDeviceTheme(config: android.content.res.Configuration) {
        try {
            val currentNightMask = config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
            val prefs = getSharedPreferences("moviznow_launcher_icon_sync", MODE_PRIVATE)
            val lastNightMask = prefs.getInt("last_ui_night_mask", -1)
            if (lastNightMask != currentNightMask) {
                prefs.edit().putInt("last_ui_night_mask", currentNightMask).apply()
                val receiverComponent = android.content.ComponentName(this, LauncherIconSyncReceiver::class.java)
                val newState = if (currentNightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES) {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                packageManager.setComponentEnabledSetting(
                    receiverComponent,
                    newState,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            }
        } catch (_: Exception) {
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val imageHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 48
                    maxRequestsPerHost = 16
                }
            )
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.28)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(true)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_image_cache"))
                    .maxSizeBytes(150L * 1024L * 1024L) // 150 MB
                    .build()
            }
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(12))
            .decoderDispatcher(Dispatchers.Default.limitedParallelism(4))
            .bitmapFactoryMaxParallelism(4)
            .allowHardware(true)
            .allowRgb565(false)
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
    }
}

class LauncherIconSyncReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
        // No-op receiver used to notify LauncherApps of UI mode icon resource changes
    }
}
