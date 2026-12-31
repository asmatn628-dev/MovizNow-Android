package com.moviznow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.model.InAppNotification
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.data.util.SafeStorage
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700

@Composable
fun NotificationMenu(
    userProfile: UserProfile?,
    notifications: List<InAppNotification>,
    onMarkRead: () -> Unit,
    onNotificationClick: (InAppNotification) -> Unit,
    languageManager: LanguageManager,
    modifier: Modifier = Modifier
) {
    // Show notification bell for signed-in users or when notifications exist for guests
    if (userProfile == null && notifications.isEmpty()) return

    val context = LocalContext.current
    val safeStorage = remember { SafeStorage.getInstance(context) }
    val currentLang by languageManager.currentLanguage.collectAsState()
    fun t(key: String): String = languageManager.getString(key)

    var isOpen by remember { mutableStateOf(false) }

    val uidKey = userProfile?.uid?.takeIf { it.isNotBlank() } ?: "guest"

    // Parse last check timestamp from profile or local storage using ChunkMetaUtils.parseVersionTime
    val persistedLastCheckTime = remember(userProfile?.lastNotificationCheck, uidKey) {
        val profileTime = ChunkMetaUtils.parseVersionTime(userProfile?.lastNotificationCheck)
        val localStored = safeStorage.getItem("last_notification_check_$uidKey")
        val localTime = ChunkMetaUtils.parseVersionTime(localStored)
        maxOf(profileTime, localTime)
    }

    var localLastCheckTime by remember(persistedLastCheckTime) {
        mutableLongStateOf(persistedLastCheckTime)
    }
    var modalSnapshotCheckTime by remember {
        mutableLongStateOf(persistedLastCheckTime)
    }

    val unreadCount = remember(notifications, localLastCheckTime, isOpen) {
        if (isOpen) 0
        else notifications.count { notif ->
            val notifTime = ChunkMetaUtils.parseVersionTime(notif.createdAt)
            notifTime > localLastCheckTime
        }
    }

    val modalUnreadCount = remember(notifications, modalSnapshotCheckTime) {
        notifications.count { notif ->
            val notifTime = ChunkMetaUtils.parseVersionTime(notif.createdAt)
            notifTime > modalSnapshotCheckTime
        }
    }

    fun handleOpen() {
        modalSnapshotCheckTime = localLastCheckTime
        val nowMs = System.currentTimeMillis()
        localLastCheckTime = nowMs
        isOpen = true
        onMarkRead()
    }

    Box(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.size(36.dp)
        ) {
            IconButton(
                onClick = { handleOpen() },
                modifier = Modifier.tvFocusTarget(
                    label = if (unreadCount > 0) "${t("Notifications")} ($unreadCount unread)" else t("Notifications"),
                    category = "HEADER",
                    actionHint = "OK • Open",
                    shape = CircleShape,
                    scaleOnFocus = 1.12f
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = t("Notifications"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (unreadCount > 0) {
            val badgeText = if (unreadCount > 99) "99+" else unreadCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEF4444))
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(horizontal = if (unreadCount > 9) 4.dp else 0.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = if (unreadCount > 99) 7.5.sp else 9.sp,
                    lineHeight = if (unreadCount > 99) 8.sp else 9.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    )
                )
            }
        }

        AnimatedModalDialog(
            visible = isOpen,
            onDismissRequest = { isOpen = false },
            style = ModalAnimationStyle.POPOVER,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            backdropColor = Color.Black.copy(alpha = 0.55f),
            dismissOnBackdropClick = true,
            contentAlignment = Alignment.TopCenter
        ) { animateAndDismiss ->
            val configuration = LocalConfiguration.current
            val screenWidthDp = configuration.screenWidthDp
            val screenHeightDp = configuration.screenHeightDp
            val isLandscape = screenWidthDp > screenHeightDp
            val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.80f).coerceIn(480f, 640f).dp else 480.dp
            val modalMaxHeight = (screenHeightDp * 0.88f).coerceAtMost(560f).dp
            val notifListState = rememberLazyListState()
            val closeFocusRequester = remember { FocusRequester() }

            LaunchedEffect(isOpen) {
                if (isOpen) {
                    kotlinx.coroutines.delay(90L)
                    runCatching { closeFocusRequester.requestFocus() }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = if (isLandscape) 10.dp else 44.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    ),
                    shadowElevation = 16.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = modalMaxWidth)
                        .heightIn(max = modalMaxHeight)
                        .pointerInput(Unit) { detectTapGestures {} }
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Header
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 18.dp, vertical = if (isLandscape) 10.dp else 14.dp)
                        ) {
                            val isDarkModal = MaterialTheme.colorScheme.background.luminance() < 0.5f
                            val emeraldLabelModal = if (isDarkModal) Emerald500 else Emerald700
                            val emeraldIconModal = if (isDarkModal) Emerald500 else Emerald600
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Emerald500.copy(alpha = 0.15f),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Notifications,
                                            contentDescription = null,
                                            tint = emeraldIconModal,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = t("Notifications"),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (modalUnreadCount > 0) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = Emerald500.copy(alpha = 0.15f),
                                        modifier = Modifier.wrapContentSize()
                                    ) {
                                        Text(
                                            text = "$modalUnreadCount ${t("new")}",
                                            color = emeraldLabelModal,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = animateAndDismiss,
                                modifier = Modifier
                                    .size(32.dp)
                                    .focusRequester(closeFocusRequester)
                                    .tvFocusTarget(
                                        label = "Close Notifications",
                                        category = "BUTTON",
                                        shape = CircleShape,
                                        scaleOnFocus = 1.12f
                                    )
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            thickness = 0.5.dp
                        )

                        // Notifications List
                        if (notifications.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Notifications,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = t("No notifications yet"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                state = notifListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .remoteStepScroll(listState = notifListState, stepDp = 180.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                items(
                                    notifications,
                                    key = { it.id.ifEmpty { it.createdAt + it.title } }
                                ) { notif ->
                                    NotificationItemRow(
                                        notification = notif,
                                        lastCheckTime = modalSnapshotCheckTime,
                                        onItemClick = {
                                            isOpen = false
                                            onNotificationClick(notif)
                                        },
                                        languageManager = languageManager
                                    )
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f),
                                        thickness = 0.5.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationItemRow(
    notification: InAppNotification,
    lastCheckTime: Long,
    onItemClick: () -> Unit,
    languageManager: LanguageManager
) {
    val notifTime = remember(notification.createdAt) {
        ChunkMetaUtils.parseVersionTime(notification.createdAt)
    }
    val isNew = notifTime > lastCheckTime

    val timeAgoStr = remember(notifTime) {
        if (notifTime <= 0L) ""
        else {
            val diff = (System.currentTimeMillis() - notifTime).coerceAtLeast(0L)
            when {
                diff < 60_000L -> "just now"
                diff < 3600_000L -> "${diff / 60_000L}m ago"
                diff < 86400_000L -> "${diff / 3600_000L}h ago"
                else -> "${diff / 86400_000L}d ago"
            }
        }
    }

    val actionLabel = notification.buttonLabel?.takeIf { it.isNotBlank() }
        ?: if (!notification.contentId.isNullOrBlank()) {
            if (notification.type == "series") "View Series" else "View Movie"
        } else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusTarget(
                label = notification.title,
                category = "NOTIFICATION",
                actionHint = "OK • Open",
                shape = RoundedCornerShape(10.dp),
                scaleOnFocus = 1.015f
            )
            .clip(RoundedCornerShape(10.dp))
            .clickable { onItemClick() }
            .background(if (isNew) Emerald500.copy(alpha = 0.06f) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Thumbnail poster
        val resolvedNotifPoster = remember(notification.posterUrl, notification.contentId) {
            com.moviznow.app.data.util.PosterUrlUtils.resolvePosterUrl(
                notification.posterUrl,
                notification.contentId
            )
        }
        if (resolvedNotifPoster.isNotEmpty()) {
            val ctx = LocalContext.current
            val thumbReq = remember(resolvedNotifPoster) {
                buildPosterImageRequest(ctx, resolvedNotifPoster, isSmall = true)
            }
            AsyncImage(
                model = thumbReq,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .size(width = 44.dp, height = 60.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(
                        0.6.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(8.dp)
                    )
            )
        } else {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(width = 44.dp, height = 60.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = notification.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isNew) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Emerald500)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = notification.body,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = timeAgoStr,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    fontWeight = FontWeight.Medium
                )

                if (actionLabel != null) {
                    val isDarkItem = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Emerald500.copy(alpha = 0.15f),
                        modifier = Modifier.wrapContentSize()
                    ) {
                        Text(
                            text = languageManager.getString(actionLabel),
                            color = if (isDarkItem) Emerald500 else Emerald700,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
