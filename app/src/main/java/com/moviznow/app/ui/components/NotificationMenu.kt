package com.moviznow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.moviznow.app.ui.theme.Emerald500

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
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = t("Notifications"),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )

                    if (unreadCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 5.dp, y = (-5).dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                                .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                                color = Color.White,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 48.dp),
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
                        .widthIn(max = 480.dp)
                        .heightIn(max = 560.dp)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { /* consume click inside dialog */ }
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Header
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                        ) {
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
                                            tint = Emerald500,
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
                                            color = Emerald500,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = animateAndDismiss,
                                modifier = Modifier.size(28.dp)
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
                                modifier = Modifier.weight(1f),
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
            .clickable { onItemClick() }
            .background(if (isNew) Emerald500.copy(alpha = 0.06f) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Thumbnail poster
        if (!notification.posterUrl.isNullOrEmpty()) {
            AsyncImage(
                model = notification.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 44.dp, height = 60.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(
                        0.5.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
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
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Emerald500.copy(alpha = 0.15f),
                        modifier = Modifier.wrapContentSize()
                    ) {
                        Text(
                            text = languageManager.getString(actionLabel),
                            color = Emerald500,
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
