package com.moviznow.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.moviznow.app.data.extractor.HubcloudExtractor
import com.moviznow.app.data.extractor.StreamExtractor
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.data.util.CatalogLinkSanitizer
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.LinkSlotScope
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.*
import com.moviznow.app.ui.components.home.CollectionModal
import com.moviznow.app.ui.components.home.CollectionsGridModal
import com.moviznow.app.ui.screens.*
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.MovizNowTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.Identity
import com.moviznow.app.data.util.GoogleProfileFetcher

data class PendingDeepLinkEvent(
    val destination: com.moviznow.app.util.DeepLinkDestination,
    val seq: Long = System.nanoTime()
)

private data class PendingGooglePeopleSync(
    val uid: String,
    val email: String?,
    val fallbackName: String?,
    val fallbackPhoto: String?
)

class MainActivity : AppCompatActivity() {

    private val pendingDeepLinkFlow = kotlinx.coroutines.flow.MutableStateFlow<PendingDeepLinkEvent?>(null)
    private var tvFocusController: TvFocusController? = null
    private var pendingGooglePeopleSync: PendingGooglePeopleSync? = null

    private val googlePeopleAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val pending = pendingGooglePeopleSync
        pendingGooglePeopleSync = null
        if (pending == null) return@registerForActivityResult
        if (activityResult.resultCode != android.app.Activity.RESULT_OK || activityResult.data == null) {
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            try {
                val authResult = Identity.getAuthorizationClient(this@MainActivity)
                    .getAuthorizationResultFromIntent(activityResult.data)
                val accessToken = authResult.accessToken
                if (!accessToken.isNullOrBlank()) {
                    applyGooglePeopleProfile(
                        accessToken = accessToken,
                        uid = pending.uid,
                        email = pending.email,
                        fallbackName = pending.fallbackName,
                        fallbackPhoto = pending.fallbackPhoto
                    )
                }
            } catch (e: Exception) {
                android.util.Log.w("MainActivity", "Google People API auth result failed: ${e.message}", e)
            }
        }
    }

    private suspend fun applyGooglePeopleProfile(
        accessToken: String,
        uid: String,
        email: String?,
        fallbackName: String?,
        fallbackPhoto: String?
    ) {
        val people = GoogleProfileFetcher.fetchPeopleProfile(accessToken)
        val app = application as MovizNowApp
        app.firestoreRepository.syncGoogleProfileFields(
            uid = uid,
            email = email,
            displayName = people?.displayName ?: fallbackName,
            photoUrl = people?.photoUrl ?: fallbackPhoto,
            dateOfBirth = people?.dateOfBirth,
            gender = people?.gender
        )
    }

    private fun requestGooglePeopleProfileSync(
        uid: String,
        email: String?,
        fallbackName: String?,
        fallbackPhoto: String?
    ) {
        lifecycleScope.launch {
            try {
                val authRequest = GoogleProfileFetcher.buildAuthorizationRequest(email)
                val authResult = Identity.getAuthorizationClient(this@MainActivity)
                    .authorize(authRequest)
                    .await()

                val resolution = authResult.pendingIntent
                if (authResult.hasResolution() && resolution != null) {
                    pendingGooglePeopleSync = PendingGooglePeopleSync(
                        uid = uid,
                        email = email,
                        fallbackName = fallbackName,
                        fallbackPhoto = fallbackPhoto
                    )
                    googlePeopleAuthLauncher.launch(
                        IntentSenderRequest.Builder(resolution.intentSender).build()
                    )
                } else if (!authResult.accessToken.isNullOrBlank()) {
                    applyGooglePeopleProfile(
                        accessToken = authResult.accessToken!!,
                        uid = uid,
                        email = email,
                        fallbackName = fallbackName,
                        fallbackPhoto = fallbackPhoto
                    )
                }
            } catch (e: Exception) {
                android.util.Log.w("MainActivity", "Google People API authorization skipped: ${e.message}", e)
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            tvFocusController?.onRemoteKeyEvent(event.keyCode)
            if (isKeyboardBackKeyEvent(event) && event.repeatCount == 0) {
                tvFocusController?.enableRemoteMode()
                onBackPressedDispatcher.onBackPressed()
                return true
            }
        } else if (event.action == android.view.KeyEvent.ACTION_UP && isKeyboardBackKeyEvent(event)) {
            return true
        }
        if (tvFocusController?.activeKeyInterceptor?.invoke(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            val toolType = if (ev.pointerCount > 0) ev.getToolType(0) else android.view.MotionEvent.TOOL_TYPE_UNKNOWN
            if (toolType != android.view.MotionEvent.TOOL_TYPE_MOUSE) {
                tvFocusController?.onTouchInteraction()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        tvFocusController?.onPointerMotionEvent(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun dispatchIntentDeepLink(intent: android.content.Intent?) {
        // If opened from an FCM notification or notification-tap extras, trigger immediate data refresh
        val extras = intent?.extras
        if (extras != null) {
            val msgType = extras.getString("type")?.trim()?.lowercase().orEmpty()
            val hasFcmExtras = extras.containsKey("google.message_id") ||
                extras.containsKey("from") ||
                extras.containsKey("syncScope") ||
                extras.containsKey("orderId") ||
                extras.containsKey("assignedContentIds") ||
                msgType.isNotBlank()
            if (hasFcmExtras) {
                val rawNotifTitle = extras.getString("title")?.takeIf { it.isNotBlank() }
                    ?: extras.getString("gcm.notification.title")?.takeIf { it.isNotBlank() }
                val rawNotifBody = extras.getString("body")?.takeIf { it.isNotBlank() }
                    ?: extras.getString("message")?.takeIf { it.isNotBlank() }
                    ?: extras.getString("gcm.notification.body")?.takeIf { it.isNotBlank() }
                if (!rawNotifTitle.isNullOrBlank() || !rawNotifBody.isNullOrBlank()) {
                    val notifId = extras.getString("id")?.takeIf { it.isNotBlank() }
                        ?: extras.getString("notifId")?.takeIf { it.isNotBlank() }
                        ?: extras.getString("google.message_id")?.takeIf { it.isNotBlank() }
                        ?: "fcm_${System.currentTimeMillis()}"
                    val parsedTargetIds = extras.getString("targetUserIds")
                        ?.split(",")
                        ?.map { it.trim() }
                        ?.filter { it.isNotBlank() }
                        ?.distinct()
                        ?: emptyList()
                    val singleTargetUid = extras.getString("targetUserId")?.trim()?.takeIf { it.isNotBlank() }
                    val localNotif = com.moviznow.app.data.model.InAppNotification(
                        id = notifId,
                        title = rawNotifTitle ?: "MovizNow",
                        body = rawNotifBody.orEmpty(),
                        type = extras.getString("contentType")?.takeIf { it.isNotBlank() }
                            ?: msgType.ifBlank { "general" },
                        contentId = extras.getString("contentId")?.takeIf { it.isNotBlank() }
                            ?: extras.getString("content_id")?.takeIf { it.isNotBlank() },
                        posterUrl = extras.getString("posterUrl")?.takeIf { it.isNotBlank() }
                            ?: extras.getString("imageUrl")?.takeIf { it.isNotBlank() },
                        buttonUrl = extras.getString("buttonUrl")?.takeIf { it.isNotBlank() }
                            ?: extras.getString("url")?.takeIf { it.isNotBlank() }
                            ?: extras.getString("link")?.takeIf { it.isNotBlank() },
                        buttonLabel = extras.getString("buttonLabel")?.takeIf { it.isNotBlank() },
                        targetAudience = extras.getString("targetAudience")?.takeIf { it.isNotBlank() }
                            ?: if (singleTargetUid != null || parsedTargetIds.isNotEmpty()) "specific" else "all",
                        targetUserId = singleTargetUid,
                        targetUserIds = parsedTargetIds,
                        createdAt = extras.getString("createdAt")?.takeIf { it.isNotBlank() }
                            ?: com.moviznow.app.data.util.ChunkMetaUtils.getIsoUtcTimestamp()
                    )
                    (applicationContext as? com.moviznow.app.MovizNowApp)?.firestoreRepository?.appendReceivedNotification(localNotif)
                        ?: com.moviznow.app.data.util.SafeStorage.getInstance(this).addReceivedNotification(localNotif)
                }

                val scopes = mutableSetOf("notifications")
                extras.getString("syncScope")?.split(",")?.forEach { part ->
                    val clean = part.trim().lowercase()
                    if (clean == "profile" || clean == "notifications" || clean == "catalog") {
                        scopes.add(clean)
                    }
                }
                if (msgType in setOf(
                        "membership_update", "membership_expiry", "membership",
                        "order_approved", "order_declined", "order_updated", "order_status",
                        "account_updated", "user_updated", "plan_updated",
                        "assigned_content_updated", "assigned_content", "content_assigned"
                    ) || (msgType != "new_order" && (!extras.getString("orderId").isNullOrBlank() || !extras.getString("orderStatus").isNullOrBlank() || !extras.getString("assignedContentIds").isNullOrBlank()))
                ) {
                    scopes.add("profile")
                }
                if (!extras.getString("contentId").isNullOrBlank() ||
                    !extras.getString("assignedContentIds").isNullOrBlank() ||
                    msgType in setOf("movie", "series", "collection", "content", "new_content", "assigned_content_updated", "assigned_content", "content_assigned")
                ) {
                    scopes.add("catalog")
                }
                com.moviznow.app.data.util.SafeStorage.getInstance(this).markFcmDirty(scopes)
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    com.moviznow.app.data.updater.RefreshAppDataManager.executeFcmImmediateRefresh(
                        context = this@MainActivity,
                        scopes = scopes
                    )
                }
            }
        }

        val explicitRoute = intent?.getStringExtra(com.moviznow.app.data.download.InAppDownloadManager.EXTRA_OPEN_ROUTE)
        if (!explicitRoute.isNullOrBlank()) {
            pendingDeepLinkFlow.value = PendingDeepLinkEvent(
                com.moviznow.app.util.DeepLinkDestination.Screen(explicitRoute)
            )
            return
        }
        val destination = com.moviznow.app.util.DeepLinkManager.resolveDestinationFromIntent(intent)
        if (destination != com.moviznow.app.util.DeepLinkDestination.None) {
            pendingDeepLinkFlow.value = PendingDeepLinkEvent(destination)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchIntentDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        val app = application as? MovizNowApp
        val profile = app?.firestoreRepository?.currentUserProfile?.value
        val uid = profile?.uid ?: FirebaseAuth.getInstance().currentUser?.uid
        com.moviznow.app.data.service.MovizFirebaseMessagingService.checkAndHandleNotificationEnabledTransitionAsync(
            context = this,
            explicitUserId = uid,
            explicitUserEmail = profile?.email ?: FirebaseAuth.getInstance().currentUser?.email,
            forceHandle = false
        )
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            val app = application as? MovizNowApp
            val profile = app?.firestoreRepository?.currentUserProfile?.value
            val uid = profile?.uid ?: FirebaseAuth.getInstance().currentUser?.uid
            com.moviznow.app.data.service.MovizFirebaseMessagingService.checkAndHandleNotificationEnabledTransitionAsync(
                context = this,
                explicitUserId = uid,
                explicitUserEmail = profile?.email ?: FirebaseAuth.getInstance().currentUser?.email,
                forceHandle = true
            )
        }
    }

    private fun registerAppShortcuts() {
        runCatching {
            val maxShortcuts = ShortcutManagerCompat.getMaxShortcutCountPerActivity(this)
            if (maxShortcuts <= 0) return

            val definitions = listOf(
                Triple("shortcut_trending", "Trending" to "Trending Now", "moviznow://trending"),
                Triple("shortcut_new", "New" to "Newly Added", "moviznow://newly-added"),
                Triple("shortcut_watch_later", "Watch Later" to "Open Watch Later", "moviznow://watch-later"),
                Triple("shortcut_favourites", "Favourites" to "Open Favourites", "moviznow://favorites")
            )

            val icon = IconCompat.createWithResource(this, R.mipmap.ic_launcher)
            val shortcuts = definitions.take(maxShortcuts).map { (id, labels, uri) ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                ShortcutInfoCompat.Builder(this, id)
                    .setShortLabel(labels.first)
                    .setLongLabel(labels.second)
                    .setIcon(icon)
                    .setIntent(intent)
                    .build()
            }

            ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        registerAppShortcuts()

        // Ensure high-priority FCM notification channel exists immediately on app start
        com.moviznow.app.data.service.MovizFirebaseMessagingService.ensureNotificationChannel(this)

        // Extract deep link from App Link URI or FCM notification Intent extras
        dispatchIntentDeepLink(intent)

        // Initialize FCM token registration and topic subscription (defer to onResume when notifications were just re-enabled)
        if (!com.moviznow.app.data.service.MovizFirebaseMessagingService.shouldDeferInitialFcmSyncForPermissionTransition(this)) {
            com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(this)
        }

        // Note: POST_NOTIFICATIONS runtime permission is requested via the contextual
        // in-app NotificationPermissionPrompt (at high-intent moments like pending order,
        // Notify Me, or movie request) rather than blindsiding users on cold onCreate.

        val app = application as MovizNowApp
        val catalogRepo = app.catalogRepository
        val firestoreRepo = app.firestoreRepository
        val themeManager = app.themeManager
        val settingsManager = app.settingsManager
        val languageManager = app.languageManager
        val playBillingManager = app.playBillingManager

        setContent {
            val themeMode by themeManager.themeMode.collectAsState()
            val currentLanguage by languageManager.currentLanguage.collectAsState()
            val appSettings by settingsManager.settings.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val effectiveDark = remember(themeMode, systemDark) {
                themeManager.isDark(systemDark)
            }

            MovizNowTheme(darkTheme = effectiveDark) {
                val focusController = remember {
                    TvFocusController(isAndroidTvDevice(this@MainActivity)).also {
                        tvFocusController = it
                    }
                }
                val inputModeManager = androidx.compose.ui.platform.LocalInputModeManager.current
                var previousInputMode by remember { mutableStateOf(inputModeManager.inputMode) }
                LaunchedEffect(inputModeManager.inputMode) {
                    val currentMode = inputModeManager.inputMode
                    if (currentMode != previousInputMode) {
                        previousInputMode = currentMode
                        when (currentMode) {
                            androidx.compose.ui.input.InputMode.Keyboard -> focusController.enableRemoteMode()
                            androidx.compose.ui.input.InputMode.Touch -> focusController.onTouchInteraction()
                        }
                    }
                }
                val tvIndication = remember(focusController) {
                    TvFocusIndication(focusController)
                }
                CompositionLocalProvider(
                    LocalTvFocusController provides focusController,
                    LocalIndication provides tvIndication
                ) {
                val coroutineScope = rememberCoroutineScope()
                val credentialManager = remember { CredentialManager.create(this@MainActivity) }

                // State from repositories
                val allContent by catalogRepo.contentItems.collectAsState()
                val reviews by catalogRepo.reviews.collectAsState()
                val hasR2ReviewsLoaded by catalogRepo.hasR2ReviewsLoaded.collectAsState()
                val scheduledDeleteReviews by catalogRepo.scheduledDeleteReviews.collectAsState()
                val isCatalogLoaded by catalogRepo.isLoaded.collectAsState()
                val isCatalogSyncing by catalogRepo.isSyncing.collectAsState()
                val lastCatalogSyncTime by catalogRepo.lastSyncTime.collectAsState()
                val lastCatalogCheckTime by catalogRepo.lastContentCheckTime.collectAsState()
                val userProfile by firestoreRepo.currentUserProfile.collectAsState()
                val isProfileSyncing by firestoreRepo.isProfileSyncing.collectAsState()
                val repoAuthError by firestoreRepo.authErrorMessage.collectAsState()
                val favoritesSet by firestoreRepo.localFavorites.collectAsState()
                val watchLaterSet by firestoreRepo.localWatchLater.collectAsState()
                val watchedSet by firestoreRepo.localWatched.collectAsState()
                val recentlyViewedIds by firestoreRepo.recentlyViewed.collectAsState()
                val genres by catalogRepo.genres.collectAsState()
                val languages by catalogRepo.languages.collectAsState()
                val qualities by catalogRepo.qualities.collectAsState()
                val collections by catalogRepo.collections.collectAsState()
                val newContentAddedVersion by catalogRepo.newContentAddedVersion.collectAsState()
                val playStoreUpdateInfo by catalogRepo.playStoreUpdateInfo.collectAsState()
                val playBillingState by playBillingManager.uiState.collectAsState()
                LaunchedEffect(userProfile?.uid, playBillingState.isConnected) {
                    if (!userProfile?.uid.isNullOrBlank() && playBillingState.isConnected) {
                        playBillingManager.restorePurchases(silent = true)
                    }
                }

                // Persistent Screen Scroll & UI States (survives navigating to Details and back)
                val homeUiState = remember { HomeUiState() }
                val favoritesGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                val watchLaterGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                val freeMoviesListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val downloadsListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val moreListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val downloadManager = remember {
                    com.moviznow.app.data.download.InAppDownloadManager.getInstance(this@MainActivity)
                }

                // Navigation Stack State
                var currentRoute by remember { mutableStateOf("home") }
                LaunchedEffect(currentRoute, selectedContentId, userProfile?.uid, userProfile?.isGuest, userProfile?.role) {
                    com.moviznow.app.data.util.AnalyticsHelper.setUserContext(
                        context = this@MainActivity,
                        uid = userProfile?.uid,
                        isGuest = userProfile?.isGuest == true,
                        isOwner = userProfile?.role?.equals("owner", ignoreCase = true) == true
                    )
                    com.moviznow.app.data.util.AnalyticsHelper.logScreenView(
                        context = this@MainActivity,
                        screenName = currentRoute,
                        contentId = if (currentRoute == "details") selectedContentId else null
                    )
                }
                LaunchedEffect(repoAuthError, currentRoute) {
                    val err = repoAuthError
                    if (!err.isNullOrBlank() && currentRoute != "login" && currentRoute != "auth_login") {
                        Toast.makeText(this@MainActivity, err, Toast.LENGTH_LONG).show()
                        firestoreRepo.clearAuthError()
                    }
                }
                val navigationBackStack = remember { mutableStateListOf("home") }
                var selectedContentId by remember { mutableStateOf<String?>(null) }
                val detailsContentStack = remember { mutableStateListOf<String>() }
                var isNavigatingBack by remember { mutableStateOf(false) }
                val tabOrder = remember {
                    mapOf("home" to 0, "favorites" to 1, "watch_later" to 2, "downloads" to 3, "more" to 4, "profile" to 4)
                }

                // Active Streaming & Modal state — forward declared helper cleanup on route change
                var activeZipViewerTask by remember { mutableStateOf<com.moviznow.app.data.download.DownloadTaskItem?>(null) }
                var activeZipViewerSeriesTasks by remember { mutableStateOf<List<com.moviznow.app.data.download.DownloadTaskItem>>(emptyList()) }

                fun navigateTo(route: String) {
                    val targetRoute = if (BuildConfig.IS_PLAY_BUILD && route == "cart") "membership" else route
                    if (targetRoute != "downloads") {
                        activeZipViewerTask = null
                        activeZipViewerSeriesTasks = emptyList()
                    }
                    if (targetRoute == "home") {
                        isNavigatingBack = currentRoute != "home"
                        homeUiState.activeModalCollection = null
                        homeUiState.collectionModalSortOrder = "default"
                        homeUiState.isCollectionsGridModalOpen = false
                        detailsContentStack.clear()
                        navigationBackStack.clear()
                        navigationBackStack.add("home")
                        currentRoute = "home"
                        if (homeUiState.pendingHomeView != "coming_soon") {
                            coroutineScope.launch {
                                homeUiState.listState.scrollToItem(0)
                            }
                        }
                    } else if (currentRoute != targetRoute) {
                        isNavigatingBack = false
                        navigationBackStack.add(targetRoute)
                        currentRoute = targetRoute
                    }
                }

                val detailsListStates = remember { mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>() }
                val detailsSelectedSeasons = remember { mutableMapOf<String, Int>() }

                fun openContentDetails(contentId: String) {
                    isNavigatingBack = false
                    firestoreRepo.recordRecentlyViewed(contentId)
                    val clickedTitle = catalogRepo.contentItems.value.firstOrNull { it.id == contentId }?.title.orEmpty()
                    if (clickedTitle.isNotBlank()) {
                        firestoreRepo.recordContentClick(contentId, clickedTitle)
                    }
                    homeUiState.lastOpenedContentId = contentId
                    detailsListStates[contentId] = androidx.compose.foundation.lazy.LazyListState(0, 0)
                    selectedContentId = contentId
                    if (currentRoute == "details") {
                        if (detailsContentStack.lastOrNull() != contentId) {
                            detailsContentStack.add(contentId)
                        }
                    } else {
                        detailsContentStack.clear()
                        detailsContentStack.add(contentId)
                        navigateTo("details")
                    }
                }

                fun navigateBack() {
                    isNavigatingBack = true
                    if (currentRoute == "details" && detailsContentStack.size > 1) {
                        detailsContentStack.removeAt(detailsContentStack.lastIndex)
                        val prevId = detailsContentStack.last()
                        selectedContentId = prevId
                        homeUiState.lastOpenedContentId = prevId
                        return
                    }
                    if (navigationBackStack.size > 1) {
                        navigationBackStack.removeAt(navigationBackStack.lastIndex)
                        currentRoute = navigationBackStack.last()
                    }
                }

                // Persistent Global Search Popup State (used when searching from non-Home screens)
                val globalSearchUiState = remember { HomeUiState() }
                var lastBackPressTime by remember { mutableLongStateOf(0L) }

                // Search state
                var isSearchActive by remember { mutableStateOf(false) }
                var searchQuery by remember { mutableStateOf("") }
                var showUserProfileMenu by remember { mutableStateOf(false) }

                var selectedTopUpPlanId by remember { mutableStateOf("1m") }

                var cartItems by remember {
                    mutableStateOf(
                        if (BuildConfig.IS_PLAY_BUILD) emptyList()
                        else com.moviznow.app.data.util.SafeStorage.getCartItems(this@MainActivity)
                    )
                }
                fun addToCart(newItem: com.moviznow.app.data.model.OrderItemRecord) {
                    if (BuildConfig.IS_PLAY_BUILD) return
                    val alreadyExists = cartItems.any { existing ->
                        existing.contentId == newItem.contentId &&
                            existing.type == newItem.type &&
                            (newItem.type == "movie" || existing.seasonNumber == newItem.seasonNumber || (!existing.seasonId.isNullOrBlank() && existing.seasonId == newItem.seasonId))
                    }
                    if (!alreadyExists) {
                        val updated = cartItems + newItem
                        cartItems = updated
                        com.moviznow.app.data.util.SafeStorage.saveCartItems(this@MainActivity, updated)
                        Toast.makeText(this@MainActivity, "Added to Cart: ${newItem.title}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@MainActivity, "Already in Cart", Toast.LENGTH_SHORT).show()
                    }
                }
                fun removeFromCart(target: com.moviznow.app.data.model.OrderItemRecord) {
                    val updated = cartItems.filterNot { existing ->
                        existing.contentId == target.contentId &&
                            existing.type == target.type &&
                            (target.type == "movie" || existing.seasonNumber == target.seasonNumber || (!existing.seasonId.isNullOrBlank() && existing.seasonId == target.seasonId))
                    }
                    cartItems = updated
                    com.moviznow.app.data.util.SafeStorage.saveCartItems(this@MainActivity, updated)
                }
                fun clearCart() {
                    cartItems = emptyList()
                    com.moviznow.app.data.util.SafeStorage.saveCartItems(this@MainActivity, emptyList())
                }

                // Active Streaming & Modal state
                var isExtracting by remember { mutableStateOf(false) }
                var showExtractionErrorDialog by remember { mutableStateOf(false) }
                var failedExtractionInfo by remember { mutableStateOf<FailedExtractionInfo?>(null) }
                var activeStreamUrl by remember { mutableStateOf<String?>(null) }
                var activeStreamTitle by remember { mutableStateOf<String?>(null) }
                var activeStreamCandidates by remember { mutableStateOf<List<com.moviznow.app.data.model.CandidateLink>>(emptyList()) }
                var activePlaybackSession by remember { mutableStateOf<com.moviznow.app.data.model.InAppPlaybackSession?>(null) }
                var showPlaybackOptions by remember { mutableStateOf(false) }
                var showInAppPlayer by remember { mutableStateOf(false) }
                var pendingReopenZipTaskId by remember { mutableStateOf<String?>(null) }
                var playerFuUrl by remember { mutableStateOf<String?>(null) }
                var playerFuTitle by remember { mutableStateOf("") }
                var showPlayerFu by remember { mutableStateOf(false) }

                // Unified Back Handler with Double-Press Back to Exit on root screen
                BackHandler(enabled = true) {
                    when {
                        showPlayerFu -> {
                            showPlayerFu = false
                        }
                        showInAppPlayer -> {
                            showInAppPlayer = false
                        }
                        activeZipViewerTask != null -> {
                            activeZipViewerTask = null
                            activeZipViewerSeriesTasks = emptyList()
                        }
                        showPlaybackOptions -> {
                            showPlaybackOptions = false
                        }
                        showExtractionErrorDialog -> {
                            showExtractionErrorDialog = false
                        }
                        isSearchActive -> {
                            isSearchActive = false
                        }
                        showUserProfileMenu -> {
                            showUserProfileMenu = false
                        }
                        currentRoute == "details" && detailsContentStack.size > 1 -> {
                            navigateBack()
                        }
                        navigationBackStack.size > 1 -> {
                            navigateBack()
                        }
                        homeUiState.activeModalCollection != null -> {
                            homeUiState.activeModalCollection = null
                            homeUiState.collectionModalSortOrder = "default"
                        }
                        homeUiState.isCollectionsGridModalOpen -> {
                            homeUiState.isCollectionsGridModalOpen = false
                        }
                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBackPressTime < 2000L) {
                                finish()
                            } else {
                                lastBackPressTime = now
                                Toast.makeText(
                                    this@MainActivity,
                                    "Press back again to exit",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }

                val activeAuthUid = userProfile?.uid ?: com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                val isUserLoggedIn = !activeAuthUid.isNullOrBlank()
                var isAuthFlowRunning by remember { mutableStateOf(false) }
                var profilePromptDismissedThisSession by remember(activeAuthUid) { mutableStateOf(false) }
                var previousAuthUid by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(activeAuthUid) {
                    if (previousAuthUid == null && !activeAuthUid.isNullOrBlank()) {
                        profilePromptDismissedThisSession = false
                    }
                    previousAuthUid = activeAuthUid
                }

                fun findMatchedContent(rawId: String): ContentItem? {
                    val direct = catalogRepo.getContent(rawId)
                    if (direct != null) return direct
                    val currentList = catalogRepo.contentItems.value
                    val cleanId = rawId.trim().lowercase()
                    val slugClean = cleanId.replace(Regex("[^a-z0-9]+"), "-").trim('-')
                    return currentList.firstOrNull { it.id.equals(cleanId, ignoreCase = true) }
                        ?: currentList.firstOrNull { it.imdbId.equals(cleanId, ignoreCase = true) }
                        ?: currentList.firstOrNull { it.title.equals(cleanId, ignoreCase = true) }
                        ?: currentList.firstOrNull { it.title.replace(" ", "-").equals(cleanId, ignoreCase = true) }
                        ?: currentList.firstOrNull {
                            it.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') == slugClean
                        }
                }

                suspend fun executeDeepLink(destination: com.moviznow.app.util.DeepLinkDestination) {
                    isSearchActive = false
                    showUserProfileMenu = false

                    when (destination) {
                        is com.moviznow.app.util.DeepLinkDestination.Content -> {
                            homeUiState.activeModalCollection = null
                            homeUiState.isCollectionsGridModalOpen = false
                            var matched = findMatchedContent(destination.id)
                            if (matched == null && isUserLoggedIn) {
                                matched = try {
                                    catalogRepo.fetchCatalogItemById(destination.id)
                                } catch (_: Exception) {
                                    null
                                }
                                if (matched == null) {
                                    try {
                                        catalogRepo.checkAndSyncCatalog(force = true)
                                    } catch (_: Exception) {}
                                    matched = findMatchedContent(destination.id)
                                }
                            }
                            if (matched != null) {
                                openContentDetails(matched.id)
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Title not found in catalog yet.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        is com.moviznow.app.util.DeepLinkDestination.Collection -> {
                            val colId = destination.collectionId.trim()
                            fun resolveCollection() = catalogRepo.collections.value.firstOrNull {
                                it.id.equals(colId, ignoreCase = true) ||
                                    it.title.equals(colId, ignoreCase = true) ||
                                    it.title.replace(" ", "-").equals(colId, ignoreCase = true)
                            }

                            var matchedCol = resolveCollection()
                            if (matchedCol == null && isUserLoggedIn) {
                                try {
                                    catalogRepo.checkAndSyncCatalog(force = true)
                                } catch (_: Exception) {}
                                matchedCol = resolveCollection()
                            }

                            when {
                                colId == "71aWpZf98jb7zG6gtmgwG0" ||
                                colId == "7R6Mc6ofAVfe5XSK3PMR" ||
                                colId.equals("trending", ignoreCase = true) ||
                                colId.equals("tr", ignoreCase = true) ||
                                matchedCol?.title.equals("trending", ignoreCase = true) ||
                                matchedCol?.title.equals("trending now", ignoreCase = true) -> {
                                    homeUiState.pendingHomeView = "trending"
                                    navigateTo("home")
                                }
                                colId == "99gpp9l0t5nhv" ||
                                colId == "aWpZf98jb7zG6gtmgwG0" ||
                                colId.equals("newly_added", ignoreCase = true) ||
                                colId.equals("na", ignoreCase = true) ||
                                matchedCol?.title.equals("newly added", ignoreCase = true) -> {
                                    homeUiState.pendingHomeView = "newly_added"
                                    navigateTo("home")
                                }
                                matchedCol != null -> {
                                    homeUiState.pendingCollectionId = matchedCol.id
                                    navigateTo("home")
                                }
                                else -> {
                                    homeUiState.pendingHomeView = "all_collections"
                                    navigateTo("home")
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Collection not found. Showing all collections.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                        is com.moviznow.app.util.DeepLinkDestination.HomeView -> {
                            when (destination.view) {
                                "trending" -> {
                                    homeUiState.pendingHomeView = "trending"
                                    navigateTo("home")
                                }
                                "newly_added" -> {
                                    homeUiState.pendingHomeView = "newly_added"
                                    navigateTo("home")
                                }
                                "all_collections" -> {
                                    homeUiState.pendingHomeView = "all_collections"
                                    navigateTo("home")
                                }
                                "coming_soon" -> {
                                    homeUiState.pendingHomeView = "coming_soon"
                                    navigateTo("home")
                                }
                                "movies" -> {
                                    homeUiState.activeModalCollection = null
                                    homeUiState.isCollectionsGridModalOpen = false
                                    homeUiState.clearAll()
                                    homeUiState.selectedType = "movie"
                                    navigateTo("home")
                                }
                                "series" -> {
                                    homeUiState.activeModalCollection = null
                                    homeUiState.isCollectionsGridModalOpen = false
                                    homeUiState.clearAll()
                                    homeUiState.selectedType = "series"
                                    navigateTo("home")
                                }
                                "search" -> {
                                    homeUiState.activeModalCollection = null
                                    homeUiState.isCollectionsGridModalOpen = false
                                    homeUiState.clearAll()
                                    val q = destination.query.orEmpty()
                                    homeUiState.search = q
                                    searchQuery = q
                                    navigateTo("home")
                                }
                                else -> {
                                    homeUiState.activeModalCollection = null
                                    homeUiState.isCollectionsGridModalOpen = false
                                    navigateTo("home")
                                }
                            }
                        }
                        is com.moviznow.app.util.DeepLinkDestination.Screen -> {
                            homeUiState.activeModalCollection = null
                            homeUiState.isCollectionsGridModalOpen = false
                            if (destination.route == "top_up" && !destination.planId.isNullOrBlank()) {
                                selectedTopUpPlanId = destination.planId
                            }
                            val resolvedRoute = when (destination.route) {
                                "trial", "vip-trial" -> "membership"
                                "requests", "request" -> "contact"
                                else -> destination.route
                            }
                            navigateTo(resolvedRoute)
                        }
                        is com.moviznow.app.util.DeepLinkDestination.ExternalUrl -> {
                            com.moviznow.app.util.ExternalAppLauncher.openUrl(
                                context = this@MainActivity,
                                rawUrl = destination.url,
                                onInAppMovizNowRoute = { resolvedDest ->
                                    coroutineScope.launch {
                                        executeDeepLink(resolvedDest)
                                    }
                                }
                            )
                        }
                        is com.moviznow.app.util.DeepLinkDestination.None -> Unit
                    }
                }

                val pendingDeepLink by pendingDeepLinkFlow.collectAsState()

                // Universal Link, FCM Notification & Deep Link Dispatcher
                LaunchedEffect(pendingDeepLink, isUserLoggedIn, isCatalogLoaded) {
                    val event = pendingDeepLink ?: return@LaunchedEffect
                    if (!isUserLoggedIn || !isCatalogLoaded) return@LaunchedEffect
                    pendingDeepLinkFlow.value = null
                    executeDeepLink(event.destination)
                }

                // Refresh Firestore settings, notifications, and user profile on sign-in / app open
                LaunchedEffect(activeAuthUid) {
                    val uid = activeAuthUid
                    if (uid.isNullOrBlank()) return@LaunchedEffect

                    launch {
                        try {
                            settingsManager.refreshSettings(force = false)
                            com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                                context = this@MainActivity,
                                currentUserUid = uid,
                                currentProfile = userProfile,
                                reason = "app_open"
                            )
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.moviznow.app.data.util.AutoMetadataEnricher.runPeriodicCacheCleanup(this@MainActivity)
                            }
                        } catch (e: Exception) {
                            // Non-blocking
                        }
                    }
                }

                // Load and sync catalog from Cloudflare R2 once userProfile is resolved (playback remains gated by RoleUtils)
                LaunchedEffect(activeAuthUid, userProfile?.uid, userProfile?.role, userProfile?.status, userProfile?.expiryDate) {
                    val uid = activeAuthUid
                    if (uid.isNullOrBlank()) return@LaunchedEffect
                    val profile = userProfile
                    if (profile == null || profile.uid != uid) return@LaunchedEffect

                    catalogRepo.loadCatalog()

                    try {
                        val isLibraryEmpty = catalogRepo.contentItems.value.isEmpty()
                        val syncResult = catalogRepo.checkAndSyncCatalog(force = isLibraryEmpty)
                        if (syncResult.isSuccess && !syncResult.isUpToDate) {
                            val msg = "Catalog updated!" +
                                    if (syncResult.exportedAtPkt.isNotEmpty()) " (Updated At: ${syncResult.exportedAtPkt})" else ""
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        // Non-blocking background sync
                    }
                }

                // Check pending FCM refreshes and version.json on foreground resume (or force R2 fetch if Library empty)
                DisposableEffect(isUserLoggedIn, isCatalogLoaded, userProfile?.isPendingStandardUser) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_START && isUserLoggedIn) {
                            coroutineScope.launch {
                                try {
                                    if (com.moviznow.app.data.util.SafeStorage.getInstance(this@MainActivity).hasFcmRefreshPending()) {
                                        com.moviznow.app.data.updater.RefreshAppDataManager.executeFcmImmediateRefresh(this@MainActivity)
                                    }
                                    val uid = activeAuthUid ?: userProfile?.uid
                                    if (!uid.isNullOrBlank()) {
                                        com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                                            context = this@MainActivity,
                                            currentUserUid = uid,
                                            currentProfile = userProfile,
                                            reason = "app_open"
                                        )
                                    }
                                    val canSyncCatalog = userProfile != null
                                    if (canSyncCatalog) {
                                        if (!isCatalogLoaded) {
                                            catalogRepo.loadCatalog()
                                        }
                                        val isLibraryEmpty = catalogRepo.contentItems.value.isEmpty()
                                        val syncResult = catalogRepo.checkAndSyncCatalog(force = isLibraryEmpty)
                                        if (syncResult.isSuccess && !syncResult.isUpToDate) {
                                            val msg = "Catalog updated!" +
                                                    if (syncResult.exportedAtPkt.isNotEmpty()) " (Updated At: ${syncResult.exportedAtPkt})" else ""
                                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } catch (e: Exception) {
                                    // Non-blocking foreground version check
                                }
                            }
                        }
                    }
                    this@MainActivity.lifecycle.addObserver(observer)
                    onDispose {
                        this@MainActivity.lifecycle.removeObserver(observer)
                    }
                }

                // Track foreground time spent in Android app locally (synced as `android_timeSpent` on user sync)
                val isTrackableAndroidTimeUser = isUserLoggedIn &&
                    !activeAuthUid.isNullOrBlank() &&
                    userProfile?.isGuest != true &&
                    !userProfile?.role.equals("owner", ignoreCase = true)

                DisposableEffect(activeAuthUid, isTrackableAndroidTimeUser) {
                    val trackerUid = activeAuthUid
                    val isStarted = this@MainActivity.lifecycle.currentState.isAtLeast(
                        androidx.lifecycle.Lifecycle.State.STARTED
                    )
                    if (isTrackableAndroidTimeUser && isStarted) {
                        com.moviznow.app.data.util.AndroidTimeTracker.onForegroundStart(
                            context = this@MainActivity,
                            uid = trackerUid,
                            isEligible = true
                        )
                    } else {
                        com.moviznow.app.data.util.AndroidTimeTracker.onForegroundStop(this@MainActivity)
                    }

                    val timeObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        when (event) {
                            androidx.lifecycle.Lifecycle.Event.ON_START -> {
                                com.moviznow.app.data.util.AndroidTimeTracker.onForegroundStart(
                                    context = this@MainActivity,
                                    uid = trackerUid,
                                    isEligible = isTrackableAndroidTimeUser
                                )
                            }
                            androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                                com.moviznow.app.data.util.AndroidTimeTracker.onForegroundStop(this@MainActivity)
                            }
                            else -> Unit
                        }
                    }
                    this@MainActivity.lifecycle.addObserver(timeObserver)
                    onDispose {
                        this@MainActivity.lifecycle.removeObserver(timeObserver)
                        com.moviznow.app.data.util.AndroidTimeTracker.onForegroundStop(this@MainActivity)
                    }
                }

                fun launchGoogleSignIn() {
                    coroutineScope.launch {
                        isAuthFlowRunning = true
                        firestoreRepo.clearAuthError()
                        try {
                            val googleIdOption = GetSignInWithGoogleOption.Builder(
                                serverClientId = "460140141169-nlm0no0uhcaaaot9037sp4g31r36i808.apps.googleusercontent.com"
                            ).build()

                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(googleIdOption)
                                .build()

                            val result = credentialManager.getCredential(
                                request = request,
                                context = this@MainActivity
                            )

                            val credential = result.credential
                            if (credential is androidx.credentials.CustomCredential &&
                                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                            ) {
                                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                                val authCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                                val authResult = FirebaseAuth.getInstance().signInWithCredential(authCredential).await()
                                val signedInUser = authResult.user
                                if (signedInUser != null) {
                                    val googlePhoto = GoogleProfileFetcher.upgradeGooglePhotoUrl(
                                        googleIdTokenCredential.profilePictureUri?.toString()
                                            ?: signedInUser.photoUrl?.toString()
                                    )
                                    val googleName = googleIdTokenCredential.displayName
                                        ?: signedInUser.displayName

                                    // 1. Immediately run merge/sync and persist Google profile photo, name & provider into Firestore
                                    val syncError = firestoreRepo.syncGoogleProfileFields(
                                        uid = signedInUser.uid,
                                        email = signedInUser.email,
                                        displayName = googleName,
                                        photoUrl = googlePhoto
                                    )
                                    if (!syncError.isNullOrBlank()) {
                                        Toast.makeText(this@MainActivity, syncError, Toast.LENGTH_LONG).show()
                                        return@launch
                                    }

                                    // 2. Silently request Google People API scopes for Date of Birth, Gender & high-res Photo and save to Firestore
                                    requestGooglePeopleProfileSync(
                                        uid = signedInUser.uid,
                                        email = signedInUser.email,
                                        fallbackName = googleName,
                                        fallbackPhoto = googlePhoto
                                    )

                                    com.moviznow.app.data.service.MovizFirebaseMessagingService.syncFcmTokenWithBackend(
                                        context = this@MainActivity,
                                        explicitUserId = signedInUser.uid,
                                        explicitUserEmail = signedInUser.email,
                                        forceFirestoreSync = true,
                                        rotateToken = true
                                    )
                                    profilePromptDismissedThisSession = false
                                }
                                Toast.makeText(this@MainActivity, "Signed in successfully!", Toast.LENGTH_SHORT).show()
                                if (currentRoute == "login") navigateBack()
                            }
                        } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
                            Toast.makeText(this@MainActivity, "Sign-in was cancelled.", Toast.LENGTH_SHORT).show()
                        } catch (e: androidx.credentials.exceptions.NoCredentialException) {
                            Toast.makeText(
                                this@MainActivity,
                                "No Google account found on device. You can sign in directly with your Email below.",
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (e: GetCredentialException) {
                            val msg = e.localizedMessage ?: "Unknown error"
                            if (msg.contains("16") || msg.contains("cancel", ignoreCase = true)) {
                                Toast.makeText(this@MainActivity, "Sign-in cancelled or no account selected.", Toast.LENGTH_SHORT).show()
                            } else if (msg.contains("10") || msg.contains("DEVELOPER_ERROR")) {
                                Toast.makeText(this@MainActivity, "Google Play Services not configured for this package. Use Email Sign-In below.", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(this@MainActivity, "Sign-in: $msg. Try Email Sign-In below.", Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            val errMsg = if (FirestoreRepository.isQuotaExceededException(e)) {
                                FirestoreRepository.QUOTA_EXCEEDED_ERROR_MESSAGE
                            } else {
                                "Error: ${e.message}"
                            }
                            Toast.makeText(this@MainActivity, errMsg, Toast.LENGTH_LONG).show()
                        } finally {
                            isAuthFlowRunning = false
                        }
                    }
                }

                fun handleEmailSignIn(email: String) {
                    firestoreRepo.signInWithEmail(email) { success, error ->
                        if (success) {
                            profilePromptDismissedThisSession = false
                            Toast.makeText(this@MainActivity, "Connected as $email", Toast.LENGTH_SHORT).show()
                            if (currentRoute == "login") navigateBack()
                        } else {
                            Toast.makeText(this@MainActivity, error ?: "Failed to sign in", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                fun launchDownloadedFilePlayback(
                    filePath: String,
                    fileTitle: String,
                    resolvedContentKey: String,
                    posterUrl: String
                ) {
                    val fileUri = android.net.Uri.fromFile(java.io.File(filePath)).toString()
                    var enrichedKey = resolvedContentKey
                    var matchedSeries: ContentItem? = null
                    var matchedSeason: Int? = null
                    var matchedEpisode: com.moviznow.app.data.model.EpisodeItem? = null
                    val sxeMatch = Regex("""(?i)\bS(\d{1,2})\s*[._-]?\s*E(\d{1,3})\b""").find("$fileTitle $filePath")
                    if (sxeMatch != null) {
                        val sNum = sxeMatch.groupValues[1].toIntOrNull()
                        val eNum = sxeMatch.groupValues[2].toIntOrNull()
                        if (sNum != null && eNum != null) {
                            matchedSeason = sNum
                            val epKeyMatch = Regex("""^ep_(.+)_s\d+_e\d+$""").find(resolvedContentKey)
                            val explicitCid = epKeyMatch?.groupValues?.getOrNull(1)
                            matchedSeries = if (!explicitCid.isNullOrBlank() && !explicitCid.startsWith("zippack_")) {
                                catalogRepo.getContent(explicitCid)
                            } else {
                                val cleanedLookup = fileTitle
                                    .replace(Regex("""(?i)\bS\d{1,2}\s*E\d{1,3}\b.*"""), "")
                                    .replace(Regex("""(?i)\s*-\s*(?:2160p|1440p|1080p|720p|540p|480p|360p).*"""), "")
                                    .trim()
                                allContent.firstOrNull { item ->
                                    item.type.equals("series", ignoreCase = true) &&
                                        item.title.trim().equals(cleanedLookup, ignoreCase = true)
                                }
                            }
                            if (matchedSeries != null && !matchedSeries.id.startsWith("zippack_")) {
                                enrichedKey = com.moviznow.app.data.util.PlaybackProgressStore.episodeKey(
                                    matchedSeries.id,
                                    sNum,
                                    eNum
                                )
                            }
                            val catSeason = matchedSeries?.seasons?.firstOrNull { it.seasonNumber == sNum }
                            matchedEpisode = catSeason?.episodes?.firstOrNull { it.episodeNumber == eNum }
                                ?: com.moviznow.app.data.model.EpisodeItem(
                                    episodeNumber = eNum,
                                    title = "Episode $eNum"
                                )
                        }
                    }
                    pendingReopenZipTaskId = null
                    activeStreamCandidates = emptyList()
                    activeStreamUrl = fileUri
                    activeStreamTitle = fileTitle
                    activePlaybackSession = com.moviznow.app.data.model.InAppPlaybackSession(
                        contentKey = enrichedKey,
                        content = matchedSeries,
                        seasonNumber = matchedSeason,
                        episode = matchedEpisode,
                        title = fileTitle,
                        streamUrl = fileUri,
                        posterUrl = posterUrl
                    )
                    showInAppPlayer = true
                }

                fun launchZipEpisodePlayback(
                    zipTask: com.moviznow.app.data.download.DownloadTaskItem,
                    selectedEntry: com.moviznow.app.data.util.ZipVideoEntry,
                    allEntries: List<com.moviznow.app.data.util.ZipVideoEntry>,
                    extractedFile: java.io.File,
                    fallbackEpisodeTitle: String,
                    fallbackContentKey: String
                ) {
                    val normalizedSeriesLookup = ContentFormatters.cleanSeriesBaseTitle(
                        zipTask.title,
                        zipTask.subtitle
                    ).ifBlank {
                        ContentFormatters.formatInAppDownloadTitle(zipTask.title, zipTask.subtitle)
                    }
                    val catalogItem = zipTask.contentId.takeIf { it.isNotBlank() }?.let {
                        catalogRepo.getContent(it)
                    } ?: allContent.firstOrNull { item ->
                        item.type.equals("series", ignoreCase = true) &&
                            ContentFormatters.cleanSeriesBaseTitle(item.title).equals(normalizedSeriesLookup, ignoreCase = true)
                    }
                    val resolvedQuality = ContentFormatters.extractCleanZipQuality(
                        qualityLabel = zipTask.subtitle,
                        rawFileName = selectedEntry.fileName
                    ).ifBlank {
                        ContentFormatters.resolvePlaybackQuality(zipTask.subtitle, catalogItem?.quality.orEmpty())
                    }.ifBlank {
                        selectedEntry.extension.ifBlank { "Offline" }
                    }

                    val sourceEntries = allEntries.ifEmpty { listOf(selectedEntry) }
                    val effectiveContentId = catalogItem?.id?.takeIf { it.isNotBlank() }
                        ?: zipTask.contentId.trim().ifBlank { "zippack_${zipTask.id}" }
                    var selectedSeasonObj: com.moviznow.app.data.model.SeasonItem? = null
                    var selectedEpisodeObj: com.moviznow.app.data.model.EpisodeItem? = null

                    val builtSeasons = sourceEntries
                        .groupBy { it.seasonNumber }
                        .toSortedMap()
                        .map { (seasonNum, seasonEntries) ->
                            val catalogSeason = catalogItem?.seasons?.firstOrNull {
                                it.seasonNumber == seasonNum
                            }
                            var nextFallbackEp = (seasonEntries.mapNotNull { it.episodeNumber }.maxOrNull() ?: 0) + 1
                            val builtEps = seasonEntries.map { zipEntry ->
                                val epNum = zipEntry.episodeNumber ?: (nextFallbackEp++)
                                val catalogEp = catalogSeason?.episodes?.firstOrNull {
                                    it.episodeNumber == epNum
                                }
                                val epTitle = catalogEp?.title?.takeIf {
                                    it.isNotBlank() && !ContentFormatters.isGenericEpisodeTitle(it)
                                } ?: zipEntry.displayTitle
                                val epLink = com.moviznow.app.data.model.StreamLink(
                                    id = "zip_${zipEntry.entryName.hashCode().toUInt().toString(16)}",
                                    name = resolvedQuality.ifBlank { zipEntry.extension },
                                    url = "zipentry://${android.net.Uri.encode(zipEntry.entryName)}",
                                    size = com.moviznow.app.data.download.InAppDownloadManager.formatBytes(zipEntry.uncompressedSize),
                                    unit = ""
                                )
                                val builtEp = com.moviznow.app.data.model.EpisodeItem(
                                    episodeNumber = epNum,
                                    title = epTitle,
                                    description = catalogEp?.description.orEmpty(),
                                    duration = catalogEp?.duration.orEmpty(),
                                    airDate = catalogEp?.airDate.orEmpty(),
                                    isUpcoming = false,
                                    links = listOf(epLink),
                                    id = catalogEp?.id ?: "zip_ep_${seasonNum}_$epNum"
                                )
                                if (zipEntry.entryName == selectedEntry.entryName) {
                                    selectedEpisodeObj = builtEp
                                }
                                builtEp
                            }.sortedBy { it.episodeNumber }

                            val seasonObj = com.moviznow.app.data.model.SeasonItem(
                                seasonNumber = seasonNum,
                                title = catalogSeason?.title?.takeIf { it.isNotBlank() }
                                    ?: if (seasonNum <= 0) "Specials / Bonus" else "Season $seasonNum",
                                year = catalogSeason?.year,
                                episodes = builtEps,
                                id = catalogSeason?.id ?: "s_$seasonNum"
                            )
                            if (seasonNum == selectedEntry.seasonNumber) {
                                selectedSeasonObj = seasonObj
                            }
                            seasonObj
                        }

                    val seriesDisplayTitle = catalogItem?.title?.takeIf { it.isNotBlank() }
                        ?: normalizedSeriesLookup
                    val resolvedPoster = catalogItem?.posterUrl?.takeIf { it.isNotBlank() }
                        ?: zipTask.posterUrl
                    val mergedSeriesContent = (catalogItem ?: com.moviznow.app.data.model.ContentItem(
                        id = effectiveContentId,
                        title = seriesDisplayTitle,
                        type = "series",
                        quality = resolvedQuality,
                        posterUrl = resolvedPoster
                    )).copy(
                        id = effectiveContentId,
                        title = seriesDisplayTitle,
                        type = "series",
                        posterUrl = resolvedPoster,
                        seasons = builtSeasons
                    )

                    val finalEpisode = selectedEpisodeObj
                        ?: builtSeasons.firstOrNull()?.episodes?.firstOrNull()
                    val finalSeasonNum = selectedSeasonObj?.seasonNumber ?: selectedEntry.seasonNumber
                    val finalEpisodeNum = finalEpisode?.episodeNumber ?: (selectedEntry.episodeNumber ?: 1)
                    val resolvedKey = if (selectedEntry.episodeNumber != null || !effectiveContentId.startsWith("zippack_")) {
                        com.moviznow.app.data.util.PlaybackProgressStore.episodeKey(
                            contentId = effectiveContentId,
                            seasonNumber = finalSeasonNum,
                            episodeNumber = finalEpisodeNum
                        )
                    } else {
                        fallbackContentKey
                    }
                    val formattedEpisodeTitle = if (finalEpisode != null) {
                        ContentFormatters.formatSeriesEpisodePlaybackTitle(
                            seriesTitle = seriesDisplayTitle,
                            seasonNumber = finalSeasonNum,
                            episodeNumber = finalEpisode.episodeNumber,
                            episodeTitle = finalEpisode.title,
                            quality = resolvedQuality
                        )
                    } else {
                        fallbackEpisodeTitle
                    }
                    if (!effectiveContentId.startsWith("zippack_")) {
                        com.moviznow.app.data.util.PlaybackProgressStore.saveLastSeriesEpisode(
                            context = this@MainActivity,
                            contentId = effectiveContentId,
                            seasonNumber = finalSeasonNum,
                            episodeNumber = finalEpisodeNum
                        )
                    }

                    val fileUri = android.net.Uri.fromFile(extractedFile).toString()
                    val selectedLinkId = finalEpisode?.links?.firstOrNull()?.id ?: "zip_local"
                    pendingReopenZipTaskId = null
                    activeStreamCandidates = emptyList()
                    activeStreamUrl = fileUri
                    activeStreamTitle = formattedEpisodeTitle
                    activePlaybackSession = com.moviznow.app.data.model.InAppPlaybackSession(
                        contentKey = resolvedKey,
                        content = mergedSeriesContent,
                        seasonNumber = finalSeasonNum,
                        episode = finalEpisode,
                        title = formattedEpisodeTitle,
                        streamUrl = fileUri,
                        posterUrl = resolvedPoster,
                        selectedLinkId = selectedLinkId,
                        selectedQualityLabel = resolvedQuality,
                        qualityOptions = listOf(
                            com.moviznow.app.data.model.PlayerQualityOption(
                                id = selectedLinkId,
                                label = resolvedQuality,
                                qualityName = resolvedQuality,
                                sizeText = com.moviznow.app.data.download.InAppDownloadManager.formatBytes(selectedEntry.uncompressedSize),
                                rawUrl = fileUri,
                                resolvedUrl = fileUri,
                                isDownloaded = true,
                                zipTaskId = zipTask.id,
                                zipFilePath = zipTask.filePath,
                                zipEntryName = selectedEntry.entryName,
                                zipQualityLabel = zipTask.subtitle,
                                zipSeriesTitle = seriesDisplayTitle
                            )
                        ),
                        accessibleSeasonNumbers = builtSeasons.map { it.seasonNumber }.toSet(),
                        zipTaskId = zipTask.id,
                        zipFilePath = zipTask.filePath,
                        zipQualityLabel = zipTask.subtitle,
                        zipSeriesTitle = seriesDisplayTitle,
                        zipEntries = sourceEntries
                    )
                    showInAppPlayer = true
                }

                fun handleStreamLinkClick(content: ContentItem, link: StreamLink) {
                    val formattedTitle = ContentFormatters.formatPlaybackTitle(content = content, link = link)
                    val resolvedQuality = ContentFormatters.resolvePlaybackQuality(link.name, content.quality)
                    val qualityOptions = content.movieLinks
                        .filter { !it.isSample && it.id != "sample" && CatalogLinkSanitizer.hasPlayableLink(it) }
                        .mapIndexed { idx, lk ->
                            val origIdx = content.movieLinks.indexOf(lk).takeIf { it >= 0 } ?: idx
                            val lkSlot = CatalogLinkSanitizer.buildSlotDescriptor(
                                scope = LinkSlotScope.MOVIE,
                                link = lk,
                                fallbackIndex = origIdx
                            )
                            val lkSafeRaw = lk.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                            val lkStableId = lk.id.ifBlank { "${lkSlot.scope.apiValue}_${lkSlot.linkIndex ?: origIdx}" }
                            val qn = ContentFormatters.resolvePlaybackQuality(lk.name, content.quality)
                                .ifBlank { lk.name.ifBlank { "Standard" } }
                            val sz = if (lk.size.isNotBlank()) "${lk.size} ${lk.unit}".trim() else ""
                            com.moviznow.app.data.model.PlayerQualityOption(
                                id = lkStableId,
                                label = lk.name.ifBlank { qn },
                                qualityName = qn,
                                sizeText = sz,
                                rawUrl = lkSafeRaw,
                                slotScope = lkSlot.scope.apiValue,
                                seasonNumber = lkSlot.seasonNumber,
                                episodeNumber = lkSlot.episodeNumber,
                                linkIndex = lkSlot.linkIndex
                            )
                        }
                    val contentKey = com.moviznow.app.data.util.PlaybackProgressStore.movieKey(content.id)
                    if (link.id == "selected") {
                        val safeDirectUrl = link.url.trim().takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                        firestoreRepo.recordLinkOpen(
                            content.id,
                            content.title,
                            link.name.trim().ifBlank { resolvedQuality }.ifBlank { "Stream" }
                        )
                        activeStreamTitle = formattedTitle
                        activeStreamUrl = safeDirectUrl
                        activePlaybackSession = com.moviznow.app.data.model.InAppPlaybackSession(
                            contentKey = contentKey,
                            content = content,
                            title = formattedTitle,
                            streamUrl = safeDirectUrl,
                            selectedLinkId = link.id,
                            selectedQualityLabel = resolvedQuality,
                            qualityOptions = qualityOptions
                        )
                        showPlaybackOptions = false
                        pendingReopenZipTaskId = null
                        showInAppPlayer = true
                        return
                    }
                    coroutineScope.launch {
                        isExtracting = true
                        activeStreamTitle = formattedTitle
                        val origIdx = content.movieLinks.indexOf(link).takeIf { it >= 0 } ?: 0
                        val slot = CatalogLinkSanitizer.buildSlotDescriptor(
                            scope = LinkSlotScope.MOVIE,
                            link = link,
                            fallbackIndex = origIdx
                        )
                        val stableLinkId = link.id.ifBlank { "${slot.scope.apiValue}_${slot.linkIndex ?: origIdx}" }
                        val rawUrl = link.url.trim()
                        val safeRawUrl = rawUrl.takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }.orEmpty()
                        val needsSlotExtraction = safeRawUrl.isEmpty() || HubcloudExtractor.isExtractablePageUrl(safeRawUrl)
                        try {
                            val result = if (needsSlotExtraction) {
                                StreamExtractor.extractCatalogSlot(content.id, slot)
                            } else {
                                com.moviznow.app.data.model.ExtractionResult(originalUrl = safeRawUrl, isSuccess = true, directUrl = safeRawUrl)
                            }
                            if (needsSlotExtraction && !StreamExtractor.hasValidExtractedStream(result, "")) {
                                failedExtractionInfo = FailedExtractionInfo(
                                    content = content,
                                    linkId = stableLinkId,
                                    linkName = link.name.ifBlank { resolvedQuality },
                                    linkUrl = safeRawUrl,
                                    linkSize = if (link.size.isNotBlank()) "${link.size} ${link.unit}".trim() else "",
                                    formattedTitle = formattedTitle,
                                    failureReason = result.failureReason,
                                    errorMessage = result.errorMessage.orEmpty()
                                )
                                showExtractionErrorDialog = true
                                return@launch
                            }
                            val sortedCands = StreamExtractor.sortStreamCandidates(result.candidates)
                            val finalUrl = StreamExtractor.pickBestStreamUrl(result, safeRawUrl)
                            activeStreamUrl = finalUrl
                            activeStreamCandidates = sortedCands
                            activePlaybackSession = com.moviznow.app.data.model.InAppPlaybackSession(
                                contentKey = contentKey,
                                content = content,
                                title = formattedTitle,
                                streamUrl = finalUrl,
                                selectedLinkId = stableLinkId,
                                selectedQualityLabel = resolvedQuality,
                                qualityOptions = qualityOptions.map {
                                    if (it.id == stableLinkId) it.copy(resolvedUrl = finalUrl, candidates = sortedCands) else it
                                },
                                candidates = sortedCands
                            )
                            showPlaybackOptions = true
                        } catch (e: Exception) {
                            if (needsSlotExtraction) {
                                failedExtractionInfo = FailedExtractionInfo(
                                    content = content,
                                    linkId = stableLinkId,
                                    linkName = link.name.ifBlank { resolvedQuality },
                                    linkUrl = safeRawUrl,
                                    linkSize = if (link.size.isNotBlank()) "${link.size} ${link.unit}".trim() else "",
                                    formattedTitle = formattedTitle,
                                    failureReason = if (e is java.io.IOException) {
                                        com.moviznow.app.data.model.ExtractionFailureReason.NETWORK_ERROR
                                    } else {
                                        com.moviznow.app.data.model.ExtractionFailureReason.BACKEND_ERROR
                                    },
                                    errorMessage = e.localizedMessage.orEmpty()
                                )
                                showExtractionErrorDialog = true
                            } else {
                                activeStreamUrl = safeRawUrl
                                val fallbackCandidates = listOf(com.moviznow.app.data.model.CandidateLink("Direct Stream", safeRawUrl))
                                activeStreamCandidates = fallbackCandidates
                                activePlaybackSession = com.moviznow.app.data.model.InAppPlaybackSession(
                                    contentKey = contentKey,
                                    content = content,
                                    title = formattedTitle,
                                    streamUrl = safeRawUrl,
                                    selectedLinkId = stableLinkId,
                                    selectedQualityLabel = resolvedQuality,
                                    qualityOptions = qualityOptions,
                                    candidates = fallbackCandidates
                                )
                                showPlaybackOptions = true
                            }
                        } finally {
                            isExtracting = false
                        }
                    }
                }

                val syncStatus by com.moviznow.app.data.updater.RefreshAppDataManager.syncStatus.collectAsState()
                val authRequiredPrompt by com.moviznow.app.data.updater.RefreshAppDataManager.authRequiredPrompt.collectAsState()
                val isSyncing = syncStatus is com.moviznow.app.data.updater.SyncStatus.Syncing

                val lastExportedAtPkt by catalogRepo.lastExportedAtPkt.collectAsState()
                val lastExportedAt by catalogRepo.lastExportedAt.collectAsState()

                val networkMonitor = remember { com.moviznow.app.data.util.NetworkMonitor.getInstance(this@MainActivity) }
                val isOnline by networkMonitor.isOnline.collectAsState()
                val notifications by firestoreRepo.notifications.collectAsState()

                LaunchedEffect(userProfile?.uid) {
                    userProfile?.uid?.let { uid ->
                        com.moviznow.app.data.updater.RefreshAppDataManager.start10HourAutoTimer(
                            context = this@MainActivity,
                            scope = coroutineScope,
                            currentUserUid = uid,
                            currentProfile = userProfile
                        )
                    }
                }

                // Flush any pending FCM-triggered refreshes as soon as network connectivity is restored
                LaunchedEffect(isOnline, activeAuthUid) {
                    if (isOnline && !activeAuthUid.isNullOrBlank() &&
                        com.moviznow.app.data.util.SafeStorage.getInstance(this@MainActivity).hasFcmRefreshPending()
                    ) {
                        launch {
                            try {
                                com.moviznow.app.data.updater.RefreshAppDataManager.executeFcmImmediateRefresh(this@MainActivity)
                            } catch (_: Exception) {}
                        }
                    }
                }

                val shouldShowCompleteProfileModal = remember(
                    isUserLoggedIn,
                    isProfileSyncing,
                    isAuthFlowRunning,
                    userProfile,
                    activeAuthUid,
                    currentRoute,
                    appSettings.isMaintenanceModeEnabled
                ) {
                    isUserLoggedIn &&
                        !isProfileSyncing &&
                        !isAuthFlowRunning &&
                        userProfile != null &&
                        userProfile?.uid == activeAuthUid &&
                        userProfile?.isGuest == false &&
                        userProfile?.requirePasswordReset != true &&
                        currentRoute != "login" &&
                        !appSettings.isMaintenanceModeEnabled &&
                        hasMissingMajorProfileDetails(userProfile)
                }

                val shouldShowPlayStoreUpdateModal = remember(
                    playStoreUpdateInfo,
                    isUserLoggedIn,
                    currentRoute,
                    shouldShowCompleteProfileModal,
                    showInAppPlayer,
                    showPlayerFu,
                    appSettings.isMaintenanceModeEnabled
                ) {
                    !catalogRepo.isTestBuild() &&
                        playStoreUpdateInfo != null &&
                        isUserLoggedIn &&
                        currentRoute != "login" &&
                        !shouldShowCompleteProfileModal &&
                        !showInAppPlayer &&
                        !showPlayerFu &&
                        !appSettings.isMaintenanceModeEnabled
                }

                val activeSearchState = if (currentRoute == "home") homeUiState else globalSearchUiState
                val focusManager = LocalFocusManager.current
                val isOverlayBlockingMain = isSearchActive || showInAppPlayer || activeZipViewerTask != null || showPlayerFu || showUserProfileMenu || showPlaybackOptions || shouldShowCompleteProfileModal || shouldShowPlayStoreUpdateModal
                val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

                val renderAppHeader: @Composable (Boolean) -> Unit = { verticalHeader ->
                    if (isUserLoggedIn && currentRoute != "login") {
                        Box(
                            modifier = Modifier.focusProperties {
                                if (isOverlayBlockingMain) {
                                    canFocus = false
                                }
                            }
                        ) {
                            AppHeader(
                                userProfile = userProfile,
                                notifications = notifications,
                                onMarkNotificationsRead = {
                                    coroutineScope.launch { firestoreRepo.markNotificationsAsRead() }
                                },
                                onNotificationClick = { notif ->
                                    coroutineScope.launch {
                                        when {
                                            !notif.contentId.isNullOrBlank() -> {
                                                executeDeepLink(
                                                    com.moviznow.app.util.DeepLinkDestination.Content(
                                                        id = notif.contentId,
                                                        contentType = notif.type
                                                    )
                                                )
                                            }
                                            !notif.buttonUrl.isNullOrBlank() -> {
                                                val parsed = com.moviznow.app.util.DeepLinkManager.parseLink(notif.buttonUrl)
                                                if (parsed != com.moviznow.app.util.DeepLinkDestination.None) {
                                                    executeDeepLink(parsed)
                                                }
                                            }
                                            notif.type.equals("membership", ignoreCase = true) ||
                                            notif.type.equals("plans", ignoreCase = true) ||
                                            notif.type.equals("vip", ignoreCase = true) -> {
                                                executeDeepLink(com.moviznow.app.util.DeepLinkDestination.Screen("membership"))
                                            }
                                            notif.type.equals("trending", ignoreCase = true) ||
                                            notif.type.equals("newly_added", ignoreCase = true) ||
                                            notif.type.equals("collections", ignoreCase = true) -> {
                                                executeDeepLink(com.moviznow.app.util.DeepLinkManager.parseLink(notif.type))
                                            }
                                        }
                                    }
                                },
                                onSearchClick = { isSearchActive = !isSearchActive },
                                isSearchActive = isSearchActive,
                                hasActiveFilter = activeSearchState.hasActiveFilters,
                                onClearFilters = {
                                    activeSearchState.clearAll()
                                    searchQuery = ""
                                },
                                onProfileClick = { showUserProfileMenu = true },
                                onNavigate = { route ->
                                    isSearchActive = false
                                    navigateTo(route)
                                },
                                onLoginClick = {
                                    isSearchActive = false
                                    navigateTo("login")
                                },
                                cartItemCount = if (BuildConfig.IS_PLAY_BUILD) 0 else cartItems.size,
                                showCartButton = !BuildConfig.IS_PLAY_BUILD && remember(
                                    userProfile?.uid,
                                    userProfile?.role,
                                    userProfile?.status,
                                    userProfile?.expiryDate,
                                    userProfile?.assignedContent,
                                    allContent
                                ) {
                                    com.moviznow.app.data.util.RoleUtils.hasAnyRestrictedContent(userProfile, allContent)
                                },
                                onCartClick = {
                                    if (!BuildConfig.IS_PLAY_BUILD) {
                                        isSearchActive = false
                                        navigateTo("cart")
                                    }
                                },
                                showBackButton = navigationBackStack.size > 1 || (currentRoute == "details" && detailsContentStack.size > 1),
                                onBackClick = {
                                    if (isSearchActive) {
                                        isSearchActive = false
                                    } else {
                                        navigateBack()
                                    }
                                },
                                isDarkTheme = effectiveDark,
                                onToggleTheme = {
                                    val nextMode = if (effectiveDark) com.moviznow.app.data.context.AppThemeMode.LIGHT else com.moviznow.app.data.context.AppThemeMode.DARK
                                    themeManager.setThemeMode(nextMode)
                                },
                                languageManager = languageManager,
                                headerText = appSettings.headerText.ifEmpty { "MovizNow" },
                                isVertical = verticalHeader
                            )
                        }
                    }
                }

                val isShowingDetails = isUserLoggedIn &&
                    isCatalogLoaded &&
                    currentRoute == "details" &&
                    !selectedContentId.isNullOrBlank()
                val isPendingStandardUser = userProfile?.isPendingStandardUser == true

                val baseRoute = remember(currentRoute, navigationBackStack.size) {
                    if (currentRoute == "details") {
                        navigationBackStack.lastOrNull { it != "details" } ?: "home"
                    } else {
                        currentRoute
                    }
                }

                val isCollectionOverlayVisible = isUserLoggedIn &&
                    isCatalogLoaded &&
                    baseRoute == "home" &&
                    (homeUiState.activeModalCollection != null || homeUiState.isCollectionsGridModalOpen)

                val smoothMotionEasing = remember { CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f) }
                val detailsParallaxProgress by animateFloatAsState(
                    targetValue = if (isShowingDetails) 1f else 0f,
                    animationSpec = tween(
                        durationMillis = if (isShowingDetails) 320 else 280,
                        easing = smoothMotionEasing
                    ),
                    label = "DetailsParallaxProgress"
                )

                val baseContentFocusRequester = remember { FocusRequester() }
                val detailsContentFocusRequester = remember { FocusRequester() }

                // Clear stale focus whenever foreground layer changes so keyboard/remote
                // focus never stays trapped on hidden background screens, and when remote
                // mode is active, immediately move focus into the active screen body.
                LaunchedEffect(isShowingDetails, currentRoute, selectedContentId, isOverlayBlockingMain, isCollectionOverlayVisible, isCatalogLoaded) {
                    focusManager.clearFocus(force = true)
                    focusController.clearActiveHighlight()
                    if (focusController.isRemoteMode && !isOverlayBlockingMain && !isCollectionOverlayVisible) {
                        kotlinx.coroutines.delay(90)
                        try {
                            if (isShowingDetails) {
                                detailsContentFocusRequester.requestFocus()
                            } else {
                                baseContentFocusRequester.requestFocus()
                            }
                        } catch (_: Exception) {}
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                    topBar = {
                        if (!isLandscape) {
                            Box(
                                modifier = Modifier.focusProperties {
                                    if (isShowingDetails || isOverlayBlockingMain || isCollectionOverlayVisible) {
                                        canFocus = false
                                    }
                                }
                            ) {
                                renderAppHeader(false)
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.background
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = if (isLandscape) 0.dp else innerPadding.calculateTopPadding())
                    ) {
                        val baseTransitionState = remember(isUserLoggedIn, isCatalogLoaded, isPendingStandardUser, baseRoute) {
                            when {
                                !isUserLoggedIn -> "auth_login"
                                !isCatalogLoaded && !isPendingStandardUser -> "catalog_loading"
                                else -> baseRoute
                            }
                        }

                        // Layer 1: AppHeader (Landscape rail) + Base Screen + BottomNavBar
                        // Keeps constant dimensions even while MovieDetailsScreen overlays full-bleed on Layer 2.
                        val layer1Modifier = Modifier
                            .fillMaxSize()
                            .focusProperties {
                                if (isShowingDetails || isOverlayBlockingMain || isCollectionOverlayVisible) {
                                    canFocus = false
                                }
                            }
                            .graphicsLayer {
                                if (detailsParallaxProgress > 0f && !isCollectionOverlayVisible) {
                                    translationX = -size.width * 0.14f * detailsParallaxProgress
                                    alpha = (1f - detailsParallaxProgress).coerceIn(0f, 1f)
                                }
                            }

                        Row(modifier = Modifier.fillMaxSize()) {
                            if (isLandscape) {
                                Box(
                                    modifier = Modifier
                                        .focusProperties {
                                            if (isShowingDetails || isOverlayBlockingMain || isCollectionOverlayVisible) {
                                                canFocus = false
                                            }
                                        }
                                        .graphicsLayer {
                                            if (detailsParallaxProgress > 0f && !isCollectionOverlayVisible) {
                                                alpha = (1f - detailsParallaxProgress).coerceIn(0f, 1f)
                                            }
                                        }
                                ) {
                                    renderAppHeader(true)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clipToBounds()
                            ) {

                        val renderBaseScreenBox: @Composable (Modifier) -> Unit = { boxMod ->
                            Box(
                                modifier = boxMod
                                    .focusRequester(baseContentFocusRequester)
                                    .focusGroup()
                            ) {
                                AnimatedContent(
                                    targetState = baseTransitionState,
                                    transitionSpec = {
                                        val fromTab = tabOrder[initialState]
                                        val toTab = tabOrder[targetState]

                                        when {
                                            initialState == "auth_login" || targetState == "auth_login" ||
                                            initialState == "catalog_loading" || targetState == "catalog_loading" -> {
                                                (fadeIn(animationSpec = tween(240)) + scaleIn(initialScale = 0.96f, animationSpec = tween(240)))
                                                    .togetherWith(fadeOut(animationSpec = tween(180)))
                                            }
                                            fromTab != null && toTab != null -> {
                                                val dir = if (toTab >= fromTab) 1 else -1
                                                (slideInHorizontally(animationSpec = tween(240, easing = smoothMotionEasing)) { fullWidth -> dir * (fullWidth / 7) } +
                                                    fadeIn(animationSpec = tween(200)))
                                                    .togetherWith(
                                                        slideOutHorizontally(animationSpec = tween(210, easing = smoothMotionEasing)) { fullWidth -> -dir * (fullWidth / 9) } +
                                                            fadeOut(animationSpec = tween(150))
                                                    )
                                            }
                                            isNavigatingBack -> {
                                                (slideInHorizontally(animationSpec = tween(280, easing = smoothMotionEasing)) { fullWidth -> -fullWidth / 4 } +
                                                    fadeIn(animationSpec = tween(200)))
                                                    .togetherWith(
                                                        slideOutHorizontally(animationSpec = tween(260, easing = smoothMotionEasing)) { fullWidth -> fullWidth } +
                                                            fadeOut(animationSpec = tween(180))
                                                    ).apply { targetContentZIndex = -1f }
                                            }
                                            else -> {
                                                (slideInHorizontally(animationSpec = tween(300, easing = smoothMotionEasing)) { fullWidth -> fullWidth } +
                                                    fadeIn(animationSpec = tween(160)))
                                                    .togetherWith(
                                                        slideOutHorizontally(animationSpec = tween(280, easing = smoothMotionEasing)) { fullWidth -> -fullWidth / 4 } +
                                                            fadeOut(animationSpec = tween(180))
                                                    ).apply { targetContentZIndex = 1f }
                                            }
                                        }.using(SizeTransform(clip = false))
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    label = "ScreenTransition"
                                ) { targetRoute ->
                                    when (targetRoute) {
                                "auth_login" -> {
                                    LoginScreen(
                                        firestoreRepo = firestoreRepo,
                                        userProfile = null,
                                        appSettings = appSettings,
                                        onGoogleSignInClick = { launchGoogleSignIn() },
                                        onLoginSuccess = {
                                            profilePromptDismissedThisSession = false
                                            navigateTo("home")
                                        },
                                        isDarkTheme = effectiveDark,
                                        onToggleTheme = {
                                            val nextMode = if (effectiveDark) com.moviznow.app.data.context.AppThemeMode.LIGHT else com.moviznow.app.data.context.AppThemeMode.DARK
                                            themeManager.setThemeMode(nextMode)
                                        }
                                    )
                                }
                                "catalog_loading" -> {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                        CircularProgressIndicator(color = Emerald500)
                                    }
                                }
                                "home" -> {
                                    val onHomeContentClick = remember { { id: String -> openContentDetails(id) } }
                                    val onHomeToggleFav = remember { { id: String -> firestoreRepo.toggleFavorite(id) } }
                                    val onHomeToggleWatchLater = remember { { id: String -> firestoreRepo.toggleWatchLater(id) } }
                                    val onHomeNavigateToMembership = remember { { navigateTo("membership") } }
                                    val onHomeNavigateToReviews = remember { { navigateTo("reviews") } }
                                    val onHomeNavigate = remember { { route: String -> navigateTo(route) } }
                                    val onHomeClearBackStack = remember {
                                        {
                                            detailsContentStack.clear()
                                            navigationBackStack.clear()
                                            navigationBackStack.add("home")
                                            Unit
                                        }
                                    }
                                    val currentProfileState = rememberUpdatedState(userProfile)
                                    val onHomeRefresh = remember(coroutineScope) {
                                        {
                                            coroutineScope.launch {
                                                val latestProfile = currentProfileState.value
                                                com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                                                    context = this@MainActivity,
                                                    currentUserUid = latestProfile?.uid ?: com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid,
                                                    currentProfile = latestProfile,
                                                    reason = "manual"
                                                )
                                            }
                                            Unit
                                        }
                                    }
                                    val onHomeOpenSearch = remember { { isSearchActive = true } }
                                    val onHomeSubmitMovieRequest = remember(firestoreRepo) {
                                        { title: String, type: String, year: String, cb: (Boolean, String?) -> Unit ->
                                            firestoreRepo.submitMovieRequest(title, type, year) { ok, err ->
                                                if (ok) {
                                                    com.moviznow.app.ui.components.NotificationPromptController.requestNow("movie_request")
                                                }
                                                cb(ok, err)
                                            }
                                        }
                                    }
                                    val onHomeEnrichHeroItems: suspend (List<com.moviznow.app.data.model.ContentItem>) -> Unit = remember(catalogRepo) {
                                        { heroItems ->
                                            catalogRepo.enrichCarouselItemsOnce(heroItems)
                                        }
                                    }
                                    HomeScreen(
                                        allContent = allContent,
                                        userProfile = userProfile,
                                        isProfileSyncing = isProfileSyncing,
                                        scrollingText = appSettings.scrollingText,
                                        isRefreshing = isSyncing || isCatalogSyncing,
                                        searchQuery = searchQuery,
                                        genres = genres,
                                        languages = languages,
                                        qualities = qualities,
                                        collections = collections,
                                        favorites = favoritesSet,
                                        watchLater = watchLaterSet,
                                        watched = watchedSet,
                                        recentlyViewedIds = recentlyViewedIds,
                                        onContentClick = onHomeContentClick,
                                        onToggleFavorite = onHomeToggleFav,
                                        onToggleWatchLater = onHomeToggleWatchLater,
                                        onRefresh = onHomeRefresh,
                                        onNavigateToMembership = onHomeNavigateToMembership,
                                        onNavigateToReviews = onHomeNavigateToReviews,
                                        onNavigate = onHomeNavigate,
                                        onOpenSearch = onHomeOpenSearch,
                                        onSubmitMovieRequest = onHomeSubmitMovieRequest,
                                        onClearBackStack = onHomeClearBackStack,
                                        reviews = reviews,
                                        lastExportedAtPkt = lastExportedAtPkt,
                                        newContentAddedVersion = newContentAddedVersion,
                                        homeUiState = homeUiState,
                                        onEnrichHeroItems = onHomeEnrichHeroItems
                                    )
                                }
                                "free" -> {
                                    val freeMovies = remember(allContent) { catalogRepo.getFreeContent() }
                                    FreeMoviesScreen(
                                        freeMovies = freeMovies,
                                        onContentClick = { id ->
                                            openContentDetails(id)
                                        },
                                        onBackClick = { navigateBack() },
                                        settings = appSettings,
                                        userProfile = userProfile,
                                        listState = freeMoviesListState
                                    )
                                }
                                "favorites" -> {
                                    val favs = remember(allContent, favoritesSet) {
                                        allContent.filter { favoritesSet.contains(it.id) }
                                    }
                                    FavoritesScreen(
                                        favoriteItems = favs,
                                        onContentClick = { id ->
                                            openContentDetails(id)
                                        },
                                        onExploreClick = { navigateTo("home") },
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        gridState = favoritesGridState,
                                        lastOpenedContentId = homeUiState.lastOpenedContentId
                                    )
                                }
                                "watch_later" -> {
                                    val watchlist = remember(allContent, watchLaterSet) {
                                        allContent.filter { watchLaterSet.contains(it.id) }
                                    }
                                    WatchLaterScreen(
                                        watchLaterItems = watchlist,
                                        onContentClick = { id ->
                                            openContentDetails(id)
                                        },
                                        onExploreClick = { navigateTo("home") },
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        gridState = watchLaterGridState,
                                        lastOpenedContentId = homeUiState.lastOpenedContentId
                                    )
                                }
                                "downloads" -> {
                                    DownloadsScreen(
                                        downloadManager = downloadManager,
                                        reopenZipTaskId = if (!showInAppPlayer) pendingReopenZipTaskId else null,
                                        onConsumedReopenZipTask = { pendingReopenZipTaskId = null },
                                        onOpenZipViewer = { task ->
                                            activeZipViewerTask = task
                                            activeZipViewerSeriesTasks = listOf(task)
                                        },
                                        onOpenSeriesViewer = { primaryTask, seriesTasks ->
                                            activeZipViewerTask = primaryTask
                                            activeZipViewerSeriesTasks = seriesTasks
                                        },
                                        onPlayDownloadedFile = { filePath, fileTitle, resolvedContentKey, posterUrl ->
                                            launchDownloadedFilePlayback(filePath, fileTitle, resolvedContentKey, posterUrl)
                                        },
                                        onPlayZipEpisode = { zipTask, selectedEntry, allEntries, extractedFile, fallbackEpisodeTitle, fallbackContentKey ->
                                            launchZipEpisodePlayback(
                                                zipTask = zipTask,
                                                selectedEntry = selectedEntry,
                                                allEntries = allEntries,
                                                extractedFile = extractedFile,
                                                fallbackEpisodeTitle = fallbackEpisodeTitle,
                                                fallbackContentKey = fallbackContentKey
                                            )
                                        },
                                        onOpenContentDetails = { id ->
                                            openContentDetails(id)
                                        },
                                        onExploreClick = { navigateTo("home") },
                                        listState = downloadsListState
                                    )
                                }
                                "more", "profile" -> {
                                    MoreScreen(
                                        userProfile = userProfile,
                                        currentThemeMode = themeMode,
                                        onChangeThemeMode = { mode -> themeManager.setThemeMode(mode) },
                                        onOpenAccountSettings = { navigateTo("account_settings") },
                                        onNavigate = { route -> navigateTo(route) },
                                        onSignOut = { firestoreRepo.signOut() },
                                        onLoginClick = { navigateTo("login") },
                                        onSyncCatalog = {
                                            coroutineScope.launch {
                                                val syncRes = catalogRepo.syncCatalogFromRemote()
                                                Toast.makeText(this@MainActivity, syncRes.message, Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        isSyncingCatalog = isCatalogSyncing,
                                        catalogItemCount = allContent.size,
                                        lastExportedAtPkt = lastExportedAtPkt,
                                        lastExportedAt = lastExportedAt,
                                        appSettings = appSettings,
                                        listState = moreListState
                                    )
                                }
                                "account_settings", "settings" -> {
                                    SettingsScreen(
                                        userProfile = userProfile,
                                        listState = settingsListState,
                                        isDarkTheme = effectiveDark,
                                        onToggleTheme = {
                                            val nextMode = if (effectiveDark) com.moviznow.app.data.context.AppThemeMode.LIGHT else com.moviznow.app.data.context.AppThemeMode.DARK
                                            themeManager.setThemeMode(nextMode)
                                        },
                                        currentThemeMode = themeMode,
                                        onChangeThemeMode = { mode -> themeManager.setThemeMode(mode) },
                                        currentLanguage = currentLanguage,
                                        onChangeLanguage = { lang -> languageManager.setLanguage(lang) },
                                        appSettings = appSettings,
                                        onNavigate = { route -> navigateTo(route) },
                                        onSignOut = { firestoreRepo.signOut() },
                                        onLoginClick = { navigateTo("login") },
                                        onSyncCatalog = {
                                            coroutineScope.launch {
                                                val syncRes = catalogRepo.checkAndSyncCatalog(force = true)
                                                Toast.makeText(this@MainActivity, syncRes.message, Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        isSyncingCatalog = isCatalogSyncing,
                                        lastCatalogSyncTime = lastCatalogSyncTime,
                                        lastExportedAtPkt = lastExportedAtPkt,
                                        lastExportedAt = lastExportedAt,
                                        catalogItemCount = allContent.size,
                                        onUpdateProfile = { name, phone, city, notifs, newPass, dob, gender, cb ->
                                            firestoreRepo.updateUserProfile(
                                                displayName = name,
                                                phone = phone,
                                                city = city,
                                                notificationPreferences = notifs,
                                                newPassword = newPass,
                                                dateOfBirth = dob,
                                                gender = gender,
                                                onResult = cb
                                            )
                                        },
                                        onBackClick = { navigateBack() }
                                    )
                                }

                                "membership" -> {
                                    LaunchedEffect(Unit) {
                                        playBillingManager.startConnectionAndLoad()
                                    }
                                    val trending = remember(allContent, userProfile) {
                                        RoleUtils.sortAccessibleFirst(
                                            allContent.filter { it.type == "movie" && it.posterUrl.isNotBlank() },
                                            userProfile
                                        ).take(10)
                                    }
                                    MembershipScreen(
                                        userProfile = userProfile,
                                        settings = appSettings,
                                        trendingMovies = trending,
                                        playBillingState = playBillingState,
                                        onPurchaseWithPlay = { planId ->
                                            playBillingManager.launchSubscriptionPurchase(
                                                activity = this@MainActivity,
                                                planId = planId,
                                                firebaseUid = userProfile?.uid
                                            )
                                        },
                                        onRestorePlayPurchases = {
                                            playBillingManager.restorePurchases(silent = false)
                                        },
                                        onSelectPlan = { planId ->
                                            selectedTopUpPlanId = planId
                                            navigateTo("top_up")
                                        },
                                        onContentClick = { id ->
                                            selectedContentId = id
                                            navigateTo("details")
                                        }
                                    )
                                }
                                "top_up" -> {
                                    LaunchedEffect(Unit) {
                                        playBillingManager.startConnectionAndLoad()
                                    }
                                    TopUpScreen(
                                        userProfile = userProfile,
                                        settings = appSettings,
                                        initialPlanId = selectedTopUpPlanId,
                                        playBillingState = playBillingState,
                                        onPurchaseWithPlay = { planId ->
                                            playBillingManager.launchSubscriptionPurchase(
                                                activity = this@MainActivity,
                                                planId = planId,
                                                firebaseUid = userProfile?.uid
                                            )
                                        },
                                        onRestorePlayPurchases = {
                                            playBillingManager.restorePurchases(silent = false)
                                        },
                                        onBackClick = { navigateBack() },
                                        onNavigateHome = { navigateTo("home") },
                                        onSubmitOrder = { order, callback ->
                                            firestoreRepo.createOrder(order) { success, err ->
                                                if (success) {
                                                    clearCart()
                                                    com.moviznow.app.ui.components.NotificationPromptController.requestNow("order_submitted")
                                                }
                                                callback(success, err)
                                            }
                                        },
                                        onCancelOrder = { orderId ->
                                            firestoreRepo.cancelOrder(orderId) { _, _ -> }
                                        },
                                        onClearCart = { clearCart() }
                                    )
                                }
                                "reviews" -> {
                                    val scheduledDeleteIds = remember(
                                        scheduledDeleteReviews,
                                        reviews,
                                        hasR2ReviewsLoaded,
                                        userProfile?.uid
                                    ) {
                                        com.moviznow.app.data.util.ReviewsViewUtils.reconcileScheduledDeleteReviews(
                                            entries = scheduledDeleteReviews,
                                            r2Reviews = reviews,
                                            r2Loaded = hasR2ReviewsLoaded,
                                            uid = userProfile?.uid
                                        ).pendingIdsForUser
                                    }
                                    ReviewsScreen(
                                        reviews = reviews,
                                        userProfile = userProfile,
                                        onAddReview = { rev ->
                                            val uid = rev.userId.ifBlank { userProfile?.uid.orEmpty() }
                                            if (uid.isNotBlank()) {
                                                coroutineScope.launch {
                                                    firestoreRepo.saveUserReview(
                                                        uid = uid,
                                                        text = rev.comment.ifBlank { rev.text },
                                                        rating = rev.rating,
                                                        reviewId = rev.id,
                                                        city = rev.city
                                                    )
                                                }
                                            }
                                        },
                                        onDeleteReview = { rev ->
                                            val uid = rev.userId.ifBlank { userProfile?.uid.orEmpty() }
                                            val actorUid = userProfile?.uid?.trim().orEmpty().ifBlank { uid }
                                            if (uid.isNotBlank() && rev.id.isNotBlank()) {
                                                coroutineScope.launch {
                                                    val res = firestoreRepo.deleteUserReview(uid, rev.id)
                                                    if (res.isSuccess && actorUid.isNotBlank()) {
                                                        catalogRepo.recordScheduledDeleteReview(actorUid, rev.id)
                                                    }
                                                }
                                            }
                                        },
                                        onBackClick = { navigateBack() },
                                        appName = appSettings.headerText.ifEmpty { "MovizNow" },
                                        onLoginClick = { navigateTo("login") },
                                        scheduledDeleteIds = scheduledDeleteIds,
                                        supportNumber = appSettings.supportNumber,
                                        isAdminContactEnabled = appSettings.isAdminContactEnabled
                                    )
                                }
                                "cart" -> {
                                    if (BuildConfig.IS_PLAY_BUILD) {
                                        LaunchedEffect(Unit) { navigateTo("membership") }
                                    } else {
                                        CartScreen(
                                            userProfile = userProfile,
                                            settings = appSettings,
                                            cartItems = cartItems,
                                            onRemoveItem = { item -> removeFromCart(item) },
                                            onClearCart = { clearCart() },
                                            onBackClick = { navigateBack() },
                                            onBrowseContent = { navigateTo("home") },
                                            onSubmitOrder = { order, callback ->
                                                firestoreRepo.createOrder(order) { success, err ->
                                                    if (success) {
                                                        clearCart()
                                                        com.moviznow.app.ui.components.NotificationPromptController.requestNow("order_submitted")
                                                    }
                                                    callback(success, err)
                                                }
                                            },
                                            onCancelOrder = { orderId ->
                                                firestoreRepo.cancelOrder(orderId) { _, _ -> }
                                            }
                                        )
                                    }
                                }
                                "about" -> {
                                    AboutScreen(
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        settings = appSettings
                                    )
                                }
                                "contact" -> {
                                    ContactScreen(
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        settings = appSettings
                                    )
                                }
                                "terms" -> {
                                    TermsScreen(
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        settings = appSettings
                                    )
                                }
                                "privacy" -> {
                                    PrivacyPolicyScreen(
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        settings = appSettings
                                    )
                                }
                                "login" -> {
                                    LoginScreen(
                                        firestoreRepo = firestoreRepo,
                                        userProfile = userProfile,
                                        appSettings = appSettings,
                                        onGoogleSignInClick = { launchGoogleSignIn() },
                                        onLoginSuccess = {
                                            profilePromptDismissedThisSession = false
                                            if (currentRoute == "login") navigateBack()
                                        },
                                        isDarkTheme = effectiveDark,
                                        onToggleTheme = {
                                            val nextMode = if (effectiveDark) com.moviznow.app.data.context.AppThemeMode.LIGHT else com.moviznow.app.data.context.AppThemeMode.DARK
                                            themeManager.setThemeMode(nextMode)
                                        }
                                    )
                                }
                                "admin", "admin_content", "admin_users" -> {
                                    AboutScreen(
                                        onBackClick = { navigateBack() },
                                        userProfile = userProfile,
                                        settings = appSettings
                                    )
                                }
                                    }
                                }
                            }
                        }

                        val downloadTasks by downloadManager.tasks.collectAsState()
                        val activeOrPendingDownloadsCount = remember(downloadTasks) {
                            downloadTasks.count {
                                it.status != com.moviznow.app.data.download.DownloadStatus.COMPLETED
                            }
                        }

                        val showBaseBottomBar = isUserLoggedIn && baseRoute in listOf("home", "favorites", "watch_later", "downloads", "more", "profile")
                        if (isLandscape) {
                            Row(modifier = layer1Modifier) {
                                renderBaseScreenBox(Modifier.weight(1f).fillMaxHeight())
                                if (showBaseBottomBar) {
                                    BottomNavBar(
                                        currentRoute = baseRoute,
                                        activeDownloadCount = activeOrPendingDownloadsCount,
                                        isVertical = true,
                                        onNavigate = { route ->
                                            isSearchActive = false
                                            navigateTo(route)
                                        }
                                    )
                                }
                            }
                        } else {
                            Column(modifier = layer1Modifier) {
                                renderBaseScreenBox(Modifier.weight(1f).fillMaxWidth())
                                if (showBaseBottomBar) {
                                    BottomNavBar(
                                        currentRoute = baseRoute,
                                        activeDownloadCount = activeOrPendingDownloadsCount,
                                        isVertical = false,
                                        onNavigate = { route ->
                                            isSearchActive = false
                                            navigateTo(route)
                                        }
                                    )
                                } else {
                                    Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                                }
                            }
                        }
                            }
                        }
                    }
                    }

                        // Layer 1.5: In-Window Collection & All-Collections Overlays
                        // Mounted directly beneath Layer 2 (MovieDetailsScreen) so tapping an item
                        // slides Details directly over the Collection without showing HomeScreen,
                        // and pressing Back returns directly to the same Collection & scroll position.
                        if (isUserLoggedIn && isCatalogLoaded && baseRoute == "home") {
                            val collectionContentMap = remember(allContent) { allContent.associateBy { it.id } }
                            val watchedIdsList = remember(watchedSet) { watchedSet.toList() }
                            val otherCollections = remember(collections) {
                                collections.filter { c ->
                                    c.id != "71aWpZf98jb7zG6gtmgwG0" &&
                                    c.id != "7R6Mc6ofAVfe5XSK3PMR" &&
                                    c.id != "99gpp9l0t5nhv" &&
                                    c.id != "aWpZf98jb7zG6gtmgwG0" &&
                                    c.id != "trending" &&
                                    c.id != "newly_added" &&
                                    c.id != "scroll_trending" &&
                                    c.id != "scroll_newly_added" &&
                                    !c.title.equals("trending", ignoreCase = true) &&
                                    !c.title.equals("trending now", ignoreCase = true) &&
                                    !c.title.equals("newly added", ignoreCase = true) &&
                                    c.contentIds.isNotEmpty()
                                }.sortedBy { it.order }
                            }
                            val isCollectionForeground = !isShowingDetails && !isOverlayBlockingMain

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusProperties {
                                        if (!isCollectionForeground) {
                                            canFocus = false
                                        }
                                    }
                                    .graphicsLayer {
                                        if (isCollectionOverlayVisible && detailsParallaxProgress > 0f) {
                                            translationX = -size.width * 0.14f * detailsParallaxProgress
                                            alpha = (1f - detailsParallaxProgress).coerceIn(0f, 1f)
                                        }
                                    }
                            ) {
                                CollectionModal(
                                    collection = homeUiState.activeModalCollection,
                                    onClose = {
                                        homeUiState.activeModalCollection = null
                                        homeUiState.collectionModalSortOrder = "default"
                                    },
                                    contentMap = collectionContentMap,
                                    onContentClick = { id -> openContentDetails(id) },
                                    favorites = favoritesSet,
                                    watchLater = watchLaterSet,
                                    watched = watchedIdsList,
                                    onToggleFavorite = { id -> firestoreRepo.toggleFavorite(id) },
                                    onToggleWatchLater = { id -> firestoreRepo.toggleWatchLater(id) },
                                    userProfile = userProfile,
                                    gridState = homeUiState.collectionModalGridState,
                                    watchedSet = watchedSet,
                                    lastOpenedContentId = homeUiState.lastOpenedContentId,
                                    sortOrder = homeUiState.collectionModalSortOrder,
                                    onSortOrderChange = { homeUiState.collectionModalSortOrder = it },
                                    isForeground = isCollectionForeground
                                )

                                CollectionsGridModal(
                                    isOpen = homeUiState.isCollectionsGridModalOpen,
                                    onClose = { homeUiState.isCollectionsGridModalOpen = false },
                                    collections = otherCollections,
                                    contentMap = collectionContentMap,
                                    onSelectCollection = { col ->
                                        if (homeUiState.activeModalCollection?.id != col.id) {
                                            homeUiState.collectionModalSortOrder = "default"
                                            coroutineScope.launch { homeUiState.collectionModalGridState.scrollToItem(0) }
                                        }
                                        homeUiState.activeModalCollection = col
                                    },
                                    gridState = homeUiState.collectionsGridModalState,
                                    isForeground = isCollectionForeground
                                )
                            }
                        }

                        // Soft dark scrim over Layer 1 / Layer 1.5 during MovieDetailsScreen transition
                        if (detailsParallaxProgress > 0.001f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = detailsParallaxProgress * 0.42f }
                                    .background(Color.Black)
                            )
                        }

                        // Layer 2: MovieDetailsScreen Overlay (slides directly over CollectionModal or Base Screen)
                        var renderedDetailsId by remember { mutableStateOf(selectedContentId) }
                        val wasShowingDetails = remember { mutableStateOf(false) }
                        val animateInnerDetailsSwitch = isShowingDetails && wasShowingDetails.value
                        SideEffect {
                            wasShowingDetails.value = isShowingDetails
                        }
                        if (isShowingDetails && !selectedContentId.isNullOrBlank()) {
                            renderedDetailsId = selectedContentId
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = isShowingDetails,
                            enter = slideInHorizontally(
                                animationSpec = tween(durationMillis = 320, easing = smoothMotionEasing),
                                initialOffsetX = { fullWidth -> fullWidth }
                            ) + fadeIn(
                                animationSpec = tween(durationMillis = 150, easing = LinearOutSlowInEasing)
                            ),
                            exit = slideOutHorizontally(
                                animationSpec = tween(durationMillis = 280, easing = smoothMotionEasing),
                                targetOffsetX = { fullWidth -> fullWidth }
                            ) + fadeOut(
                                animationSpec = tween(durationMillis = 200, delayMillis = 80, easing = FastOutLinearInEasing)
                            ),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusProperties {
                                        if (!isShowingDetails || isOverlayBlockingMain) {
                                            canFocus = false
                                        }
                                    }
                                    .focusRequester(detailsContentFocusRequester)
                                    .focusGroup()
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                                if (!isLandscape) {
                                    renderAppHeader(false)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                ) {
                                AnimatedContent(
                                    targetState = renderedDetailsId.orEmpty(),
                                    transitionSpec = {
                                        when {
                                            !animateInnerDetailsSwitch -> {
                                                androidx.compose.animation.EnterTransition.None
                                                    .togetherWith(androidx.compose.animation.ExitTransition.None)
                                            }
                                            isNavigatingBack -> {
                                                (slideInHorizontally(tween(280, easing = smoothMotionEasing)) { -it / 4 } + fadeIn(tween(200)))
                                                    .togetherWith(slideOutHorizontally(tween(260, easing = smoothMotionEasing)) { it } + fadeOut(tween(180)))
                                                    .apply { targetContentZIndex = -1f }
                                            }
                                            else -> {
                                                (slideInHorizontally(tween(280, easing = smoothMotionEasing)) { it } + fadeIn(tween(150)))
                                                    .togetherWith(slideOutHorizontally(tween(260, easing = smoothMotionEasing)) { -it / 4 } + fadeOut(tween(180)))
                                                    .apply { targetContentZIndex = 1f }
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    label = "DetailsContentSwitch"
                                ) { targetDetailsId ->
                                    val item = remember(targetDetailsId, allContent) {
                                        targetDetailsId.takeIf { it.isNotBlank() }?.let { catalogRepo.getContent(it) }
                                    }
                                    if (item != null) {
                                        val recs = remember(item.id, allContent.size, userProfile) {
                                            RoleUtils.sortAccessibleFirst(catalogRepo.getRecommended(item, limit = 12), userProfile)
                                        }
                                        val detailsScrollState = remember(item.id) {
                                            detailsListStates.getOrPut(item.id) { androidx.compose.foundation.lazy.LazyListState(0, 0) }
                                        }
                                        MovieDetailsScreen(
                                            content = item,
                                            recommended = recs,
                                            userProfile = userProfile,
                                            isFavorite = favoritesSet.contains(item.id),
                                            isWatchLater = watchLaterSet.contains(item.id),
                                            isWatched = watchedSet.contains(item.id),
                                            watchedEpisodeIds = watchedSet,
                                            favoritesSet = favoritesSet,
                                            watchLaterSet = watchLaterSet,
                                            listState = detailsScrollState,
                                            initialSelectedSeasonNumber = detailsSelectedSeasons[item.id],
                                            onSelectedSeasonChanged = { sNum -> detailsSelectedSeasons[item.id] = sNum },
                                            onBackClick = { navigateBack() },
                                            onHomeClick = { navigateTo("home") },
                                            onToggleFavorite = { firestoreRepo.toggleFavorite(item.id) },
                                            onToggleWatchLater = { firestoreRepo.toggleWatchLater(item.id) },
                                            onToggleWatched = { firestoreRepo.toggleWatched(item.id) },
                                            onToggleEpisodeWatched = { epId -> firestoreRepo.toggleWatched(epId) },
                                            onToggleFavoriteItem = { id -> firestoreRepo.toggleFavorite(id) },
                                            onToggleWatchLaterItem = { id -> firestoreRepo.toggleWatchLater(id) },
                                            onFilterClick = { filterType, value ->
                                                homeUiState.selectedGenre = "All"
                                                homeUiState.selectedLanguage = "All"
                                                homeUiState.selectedQuality = "All"
                                                when (filterType) {
                                                    "genre" -> homeUiState.selectedGenre = value
                                                    "language" -> homeUiState.selectedLanguage = value
                                                    "quality" -> homeUiState.selectedQuality = value
                                                }
                                                navigateTo("home")
                                                coroutineScope.launch {
                                                    homeUiState.listState.scrollToItem(0)
                                                }
                                            },
                                            onPlayInAppDirectly = { chosenUrl, chosenTitle ->
                                                pendingReopenZipTaskId = null
                                                activePlaybackSession = null
                                                activeStreamUrl = chosenUrl
                                                activeStreamTitle = chosenTitle
                                                showPlaybackOptions = false
                                                showInAppPlayer = true
                                            },
                                            onPlaySessionInApp = { session ->
                                                pendingReopenZipTaskId = null
                                                activePlaybackSession = session
                                                activeStreamUrl = session.streamUrl
                                                activeStreamTitle = session.title
                                                showPlaybackOptions = false
                                                showPlayerFu = false
                                                showInAppPlayer = true
                                            },
                                            onPlayFuInApp = { fuUrl, fuTitle ->
                                                playerFuUrl = fuUrl
                                                playerFuTitle = fuTitle
                                                showInAppPlayer = false
                                                showPlayerFu = true
                                            },
                                            onStreamLinkClick = { lk -> handleStreamLinkClick(item, lk) },
                                            onRecommendedClick = { recId ->
                                                openContentDetails(recId)
                                            },
                                            onLoginPrompt = { navigateTo("login") },
                                            cartItems = cartItems,
                                            movieFee = appSettings.movieFee.takeIf { it > 0 } ?: 50,
                                            seasonFee = appSettings.seasonFee.takeIf { it > 0 } ?: 100,
                                            onAddToCart = { cartItem -> if (!BuildConfig.IS_PLAY_BUILD) addToCart(cartItem) },
                                            onNavigateToMembership = { navigateTo("membership") },
                                            onNavigateToCart = { navigateTo(if (BuildConfig.IS_PLAY_BUILD) "membership" else "cart") },
                                            onNavigateToContact = { navigateTo("contact") },
                                            onNavigateToReviews = { navigateTo("reviews") },
                                            onNavigateToFavorites = { navigateTo("favorites") },
                                            onNavigateToWatchLater = { navigateTo("watch_later") },
                                            onNavigateToDownloads = { navigateTo("downloads") },
                                            onToggleUpcomingSubscription = { id ->
                                                val wasSubscribed = userProfile?.upcomingSubscriptions?.contains(id) == true
                                                firestoreRepo.toggleUpcomingSubscription(id)
                                                if (!wasSubscribed) {
                                                    com.moviznow.app.ui.components.NotificationPromptController.requestNow("upcoming_subscribe")
                                                }
                                            },
                                            onContentUpdated = { updated -> catalogRepo.updateContentItem(updated) }
                                        )
                                    }
                                }
                                }
                            }
                        }

                        // Extraction Progress Loader
                        if (isExtracting) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.6f)),
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(color = Emerald500)
                                        Text(text = "Extracting High-Speed Stream…", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Extraction Error Modal (shared rich dialog with Report Admin & Message Admin Directly)
                        ExtractionErrorDialog(
                            visible = showExtractionErrorDialog,
                            failedInfo = failedExtractionInfo,
                            fallbackContent = activePlaybackSession?.content,
                            userProfile = userProfile,
                            supportNumber = appSettings.supportNumber,
                            languageManager = languageManager,
                            firestoreRepo = firestoreRepo,
                            onLoginPrompt = { navigateTo("login") },
                            onDismiss = { showExtractionErrorDialog = false }
                        )

                        // Auth Re-login Required Modal
                        authRequiredPrompt?.let { promptMessage ->
                            AlertDialog(
                                onDismissRequest = {
                                    com.moviznow.app.data.updater.RefreshAppDataManager.clearAuthRequiredPrompt()
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B)
                                    )
                                },
                                title = {
                                    Text(
                                        text = languageManager.t("Sign in required"),
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                },
                                text = {
                                    Text(text = languageManager.t(promptMessage))
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            com.moviznow.app.data.updater.RefreshAppDataManager.clearAuthRequiredPrompt()
                                            firestoreRepo.signOut()
                                            navigateTo("login")
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Emerald500,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Text(
                                            text = languageManager.t("Log In"),
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                        )
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            com.moviznow.app.data.updater.RefreshAppDataManager.clearAuthRequiredPrompt()
                                        }
                                    ) {
                                        Text(text = languageManager.t("Close"))
                                    }
                                }
                            )
                        }

                        // Playback Options Bottom Sheet Modal
                        if (showPlaybackOptions && activeStreamUrl != null) {
                            val sessionContent = activePlaybackSession?.content
                            val selectedOpt = activePlaybackSession?.qualityOptions
                                ?.firstOrNull { it.id == activePlaybackSession?.selectedLinkId }
                            val modalLinkId = activePlaybackSession?.selectedLinkId.orEmpty()
                            val modalSourceUrl = selectedOpt?.rawUrl.orEmpty()
                                .takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }
                                .orEmpty()
                            val modalLinkName = selectedOpt?.label.orEmpty()
                                .ifBlank { activePlaybackSession?.selectedQualityLabel.orEmpty() }
                            val sessionContentId = sessionContent?.id.orEmpty().trim()
                            val modalSeasonNum = activePlaybackSession?.seasonNumber
                            val modalEpNum = activePlaybackSession?.episode?.episodeNumber
                            val expectedModalClid = com.moviznow.app.data.util.ClickHistoryUtils.formatReportedLinkClid(
                                contentId = sessionContentId,
                                linkName = modalLinkName.ifBlank { "Link" },
                                seasonNumber = modalSeasonNum,
                                episodeNumber = modalEpNum
                            )
                            val modalIsReported = (
                                userProfile?.reported_links.orEmpty() +
                                    com.moviznow.app.data.util.SafeStorage.getInstance(this@MainActivity).getPendingReportedLinks().orEmpty()
                                ).any { r ->
                                if (!r.status.equals("pending", ignoreCase = true)) return@any false
                                val matchesClid = r.clid.isNotBlank() && modalLinkName.isNotBlank() && r.clid.trim().equals(expectedModalClid, ignoreCase = true)
                                val sameContent = r.contentId.isBlank() || sessionContentId.isBlank() || r.contentId.trim() == sessionContentId
                                val matchesLegacy = sameContent && (
                                    (r.linkId.isNotBlank() && modalLinkId.isNotBlank() && modalLinkId != "unknown" && modalLinkId != "sample" && r.linkId.trim() == modalLinkId.trim()) ||
                                        (modalSourceUrl.isNotBlank() && r.linkUrl.orEmpty().trim() == modalSourceUrl.trim())
                                    )
                                matchesClid || matchesLegacy
                            }
                            PlaybackOptionsModal(
                                title = activeStreamTitle.orEmpty(),
                                streamUrl = activeStreamUrl!!,
                                candidates = activeStreamCandidates,
                                linkName = modalLinkName,
                                linkSize = selectedOpt?.sizeText.orEmpty(),
                                contentId = sessionContent?.id.orEmpty(),
                                contentKey = activePlaybackSession?.contentKey.orEmpty(),
                                posterUrl = sessionContent?.posterUrl.orEmpty(),
                                sourceUrl = modalSourceUrl,
                                isSeries = sessionContent?.type.equals("series", ignoreCase = true),
                                slotScope = selectedOpt?.slotScope.orEmpty().ifBlank { LinkSlotScope.MOVIE.apiValue },
                                slotSeasonNumber = selectedOpt?.seasonNumber ?: modalSeasonNum,
                                slotEpisodeNumber = selectedOpt?.episodeNumber ?: modalEpNum,
                                slotLinkIndex = selectedOpt?.linkIndex,
                                slotLinkId = modalLinkId,
                                slotLinkName = modalLinkName,
                                isLinkReported = modalIsReported,
                                onReportLink = {
                                    if (userProfile == null || userProfile?.isGuest == true) {
                                        showPlaybackOptions = false
                                        navigateTo("login")
                                    } else if (sessionContent != null) {
                                        coroutineScope.launch {
                                            val safeReportUrl = modalSourceUrl
                                                .ifBlank { activeStreamUrl.orEmpty() }
                                                .takeUnless { CatalogLinkSanitizer.isHubcloudOrIntermediateUrl(it) }
                                                .orEmpty()
                                            val (_, msg) = firestoreRepo.reportBrokenLink(
                                                content = sessionContent,
                                                linkId = modalLinkId.ifBlank { "unknown" },
                                                linkName = modalLinkName.ifBlank { "Link" },
                                                linkUrl = safeReportUrl,
                                                seasonNumber = modalSeasonNum,
                                                episodeNumber = modalEpNum
                                            )
                                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onTrackLinkOpen = { linkLabel ->
                                    if (sessionContent != null) {
                                        val sNum = activePlaybackSession?.seasonNumber
                                        val ep = activePlaybackSession?.episode
                                        val resolvedLabel = com.moviznow.app.data.util.ClickHistoryUtils.buildReportedLinkTag(
                                            linkName = linkLabel,
                                            seasonNumber = sNum,
                                            episodeNumber = ep?.episodeNumber
                                        )
                                        firestoreRepo.recordLinkOpen(sessionContent.id, sessionContent.title, resolvedLabel)
                                    }
                                },
                                onDismiss = { showPlaybackOptions = false },
                                onPlayInApp = { chosenUrl ->
                                    pendingReopenZipTaskId = null
                                    activeStreamUrl = chosenUrl
                                    activePlaybackSession = activePlaybackSession?.copy(streamUrl = chosenUrl)
                                    showInAppPlayer = true
                                },
                                onDownloadStarted = { navigateTo("downloads") }
                            )
                        }

                        // User Profile Popup Menu (from Header Avatar Click)
                        if (showUserProfileMenu) {
                            UserProfileMenu(
                                userProfile = userProfile,
                                onDismiss = { showUserProfileMenu = false },
                                onNavigate = { route ->
                                    showUserProfileMenu = false
                                    navigateTo(route)
                                },
                                currentThemeMode = themeMode,
                                onChangeThemeMode = { mode -> themeManager.setThemeMode(mode) },
                                currentLanguage = currentLanguage,
                                onChangeLanguage = { lang -> languageManager.setLanguage(lang) },
                                isRefreshingData = isSyncing || isCatalogSyncing,
                                onRefreshAppData = {
                                    coroutineScope.launch {
                                        com.moviznow.app.data.updater.RefreshAppDataManager.executeUnifiedRefreshAndSync(
                                            context = this@MainActivity,
                                            currentUserUid = userProfile?.uid ?: com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid,
                                            currentProfile = userProfile,
                                            reason = "manual"
                                        )
                                    }
                                },
                                onSubmitMovieRequest = { title, type, year, cb ->
                                    firestoreRepo.submitMovieRequest(title, type, year) { ok, err ->
                                        if (ok) {
                                            com.moviznow.app.ui.components.NotificationPromptController.requestNow("movie_request")
                                        }
                                        cb(ok, err)
                                    }
                                },
                                onSignOut = {
                                    showUserProfileMenu = false
                                    firestoreRepo.signOut()
                                },
                                onLoginClick = {
                                    showUserProfileMenu = false
                                    navigateTo("login")
                                }
                            )
                        }

                        // 50-Hour Offline Sync Warning Overlay (checked only after 3 minutes of app being open)
                        var isOfflineCheckDelayPassed by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            kotlinx.coroutines.delay(3L * 60L * 1000L) // 3 minutes delay on app open
                            isOfflineCheckDelayPassed = true
                        }

                        // Only show when 3 minutes have elapsed since app open, the device is ACTUALLY offline,
                        // not currently syncing, and last verified sync/check is > 50h old.
                        val effectiveLastSyncTime = maxOf(lastCatalogSyncTime, lastCatalogCheckTime)
                        val isOver50HoursStale = remember(effectiveLastSyncTime, isOnline, isOfflineCheckDelayPassed) {
                            isOfflineCheckDelayPassed &&
                                effectiveLastSyncTime > 0L &&
                                (System.currentTimeMillis() - effectiveLastSyncTime > 50L * 3600L * 1000L)
                        }
                        var dismiss50hWarning by remember { mutableStateOf(false) }

                        // If the user has internet and data is >50h stale after the 3-min check, silently sync in background
                        LaunchedEffect(isOnline, isOver50HoursStale, isUserLoggedIn, isPendingStandardUser) {
                            if (isOnline && isOver50HoursStale && isUserLoggedIn && !isPendingStandardUser) {
                                try {
                                    catalogRepo.checkAndSyncCatalog(force = false)
                                } catch (_: Exception) {}
                            }
                        }

                        if (isOfflineCheckDelayPassed && !isOnline && isOver50HoursStale && !isCatalogSyncing && !isSyncing && isUserLoggedIn && !dismiss50hWarning && !isPendingStandardUser) {
                            val lastSyncDateStr = remember(effectiveLastSyncTime) {
                                val sdf = java.text.SimpleDateFormat("MMM dd, yyyy HH:mm", java.util.Locale.getDefault())
                                sdf.format(java.util.Date(effectiveLastSyncTime))
                            }
                            SyncErrorOverlay(
                                lastSyncedDate = lastSyncDateStr,
                                isSyncing = isCatalogSyncing || isSyncing,
                                onRetry = {
                                    coroutineScope.launch {
                                        val res = catalogRepo.checkAndSyncCatalog(force = false)
                                        if (res.isSuccess) {
                                            dismiss50hWarning = true
                                        }
                                        Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }

                        // Full-screen System Maintenance Mode Overlay
                        if (appSettings.isMaintenanceModeEnabled) {
                            MaintenanceOverlay(
                                message = appSettings.maintenanceMessage,
                                estimatedEndTime = appSettings.maintenanceEndTime,
                                onRefresh = {
                                    settingsManager.refreshSettings(force = true)
                                }
                            )
                        }

                        // Global Search & Filters Popup (accessible from any screen via AppHeader Search button)
                        GlobalSearchPopup(
                            isOpen = isSearchActive,
                            isHomeScreen = currentRoute == "home",
                            allContent = allContent,
                            genres = genres,
                            languages = languages,
                            qualities = qualities,
                            userProfile = userProfile,
                            favorites = favoritesSet,
                            watchLater = watchLaterSet,
                            watched = watchedSet,
                            homeUiState = activeSearchState,
                            onContentClick = { id ->
                                isSearchActive = false
                                openContentDetails(id)
                            },
                            onToggleFavorite = { id -> firestoreRepo.toggleFavorite(id) },
                            onToggleWatchLater = { id -> firestoreRepo.toggleWatchLater(id) },
                            onDismiss = { isSearchActive = false }
                        )

                        val hasVisibleBottomNavBar = !isLandscape &&
                            isUserLoggedIn &&
                            isCatalogLoaded &&
                            baseRoute in listOf("home", "favorites", "watch_later", "downloads", "more", "profile") &&
                            !isShowingDetails &&
                            !isSearchActive

                        // Floating Sync Status Banner
                        SyncBanner(
                            syncStatus = syncStatus,
                            languageManager = languageManager,
                            onClearStatus = {
                                com.moviznow.app.data.updater.RefreshAppDataManager.clearSyncStatus()
                            },
                            modifier = Modifier
                                .align(androidx.compose.ui.Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = if (hasVisibleBottomNavBar) 92.dp else 12.dp)
                        )

                        // Floating Push Notification Permission Prompt (7.5s delayed)
                        if (isUserLoggedIn) {
                            NotificationPermissionPrompt(
                                userProfile = userProfile,
                                onEnableNotifications = {
                                    coroutineScope.launch {
                                        com.moviznow.app.data.service.MovizFirebaseMessagingService.handleNotificationEnabledTransition(
                                            context = this@MainActivity,
                                            explicitUserId = activeAuthUid,
                                            explicitUserEmail = userProfile?.email ?: FirebaseAuth.getInstance().currentUser?.email,
                                            forceHandle = true,
                                            onBeforeSyncEnablePrefs = {
                                                firestoreRepo.enableFcmNotificationsCompact()
                                            }
                                        )
                                    }
                                },
                                languageManager = languageManager,
                                modifier = Modifier
                                    .align(androidx.compose.ui.Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = if (hasVisibleBottomNavBar) 92.dp else 12.dp)
                            )
                        }

                        // Offline Banner and Role-based Gate
                        if (isUserLoggedIn) {
                            OfflineBanner(
                                isOnline = isOnline,
                                userProfile = userProfile,
                                hasCache = allContent.isNotEmpty(),
                                onLoginClick = { navigateTo("login") },
                                onBuyMembershipClick = { navigateTo("membership") },
                                onRetryConnection = {
                                    coroutineScope.launch {
                                        catalogRepo.syncCatalogFromRemote()
                                    }
                                },
                                languageManager = languageManager,
                                modifier = Modifier
                                    .align(androidx.compose.ui.Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = if (hasVisibleBottomNavBar) 92.dp else 12.dp)
                            )

                            // Delayed Membership Reminder Floating Pill & Modal (Non-Active Members)
                            MembershipReminderBanner(
                                userProfile = userProfile,
                                isProfileSyncing = isProfileSyncing,
                                isPlayerActive = showInAppPlayer || showPlayerFu,
                                currentRoute = currentRoute,
                                hasBottomNavBar = hasVisibleBottomNavBar,
                                onNavigateToTopUp = { planId ->
                                    selectedTopUpPlanId = planId
                                    navigateTo("top_up")
                                },
                                onNavigateToMembership = { navigateTo("membership") },
                                languageManager = languageManager
                            )
                        }

                    // Post-Login Complete Profile Modal (mandatory until Full Name, WhatsApp Number, City are filled)
                    CompleteProfileModal(
                        visible = shouldShowCompleteProfileModal,
                        userProfile = userProfile,
                        onSave = { fullName, whatsappNumber, city, cb ->
                            firestoreRepo.updateUserProfile(
                                displayName = fullName,
                                phone = whatsappNumber,
                                city = city,
                                notificationPreferences = userProfile?.notificationPreferences,
                                newPassword = null,
                                dateOfBirth = null,
                                gender = null,
                                onResult = { ok, err ->
                                    cb(ok, err)
                                }
                            )
                        },
                        onDismiss = {}
                    )

                    // Play Store Update Reminder (hidden on test/debug builds)
                    PlayStoreUpdateModal(
                        visible = shouldShowPlayStoreUpdateModal,
                        updateInfo = playStoreUpdateInfo,
                        onDismiss = {
                            catalogRepo.dismissPlayStoreUpdatePrompt()
                        }
                    )

                    // Persistent Series / ZIP Pack Episodes & Seasons Overlay (mounted right beneath InAppPlayer so Back reveals it directly)
                    activeZipViewerTask?.let { zipTask ->
                        ZipViewerModal(
                            task = zipTask,
                            seriesTasks = activeZipViewerSeriesTasks.ifEmpty { listOf(zipTask) },
                            isForeground = !showInAppPlayer,
                            onDismiss = {
                                activeZipViewerTask = null
                                activeZipViewerSeriesTasks = emptyList()
                            },
                            onPlayEpisode = { filePath, fileTitle, resolvedContentKey, posterUrl ->
                                launchDownloadedFilePlayback(filePath, fileTitle, resolvedContentKey, posterUrl)
                            },
                            onPlayZipEpisode = { t, entry, allEntries, outFile, epTitle, epKey ->
                                launchZipEpisodePlayback(t, entry, allEntries, outFile, epTitle, epKey)
                            }
                        )
                    }

                    // Top-level Fullscreen & PiP In-App Player (rendered outside Scaffold so AppHeader & BottomNavBar never show in player or PiP)
                    InAppPlayer(
                        visible = showInAppPlayer && !activeStreamUrl.isNullOrBlank(),
                        title = activeStreamTitle.orEmpty(),
                        streamUrl = activeStreamUrl.orEmpty(),
                        session = activePlaybackSession,
                        onMarkEpisodeWatched = { epWatchKey ->
                            firestoreRepo.markWatched(epWatchKey)
                        },
                        onClose = { showInAppPlayer = false }
                    )

                    // Top-level Fullscreen PlayerFU (play4u.org IMDb stream embed)
                    PlayerFU(
                        visible = showPlayerFu && !playerFuUrl.isNullOrBlank(),
                        url = playerFuUrl.orEmpty(),
                        title = playerFuTitle,
                        onClose = { showPlayerFu = false }
                    )
                }
                }
            }
        }
    }
}
