package com.moviznow.app.ui.components.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.model.CollectionItem
import com.moviznow.app.data.model.ContentItem
import androidx.compose.foundation.shape.CircleShape
import com.moviznow.app.ui.components.AnimatedModalOverlay
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.theme.Emerald500

@Composable
fun CollectionModal(
    collection: CollectionItem?,
    onClose: () -> Unit,
    contentMap: Map<String, ContentItem>,
    onContentClick: (String) -> Unit,
    favorites: Set<String>,
    watchLater: Set<String>,
    watched: List<String>,
    onToggleFavorite: (String) -> Unit,
    onToggleWatchLater: (String) -> Unit,
    userProfile: UserProfile? = null,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    watchedSet: Set<String> = emptySet(),
    lastOpenedContentId: String? = null,
    sortOrder: String? = null,
    onSortOrderChange: ((String) -> Unit)? = null,
    isForeground: Boolean = true
) {
    var cachedCollection by remember { mutableStateOf(collection) }
    if (collection != null) {
        cachedCollection = collection
    }
    val displayCollection = cachedCollection ?: return

    val context = LocalContext.current
    var internalSortOrder by remember(displayCollection.id) { mutableStateOf("default") }
    val activeSortOrder = sortOrder ?: internalSortOrder
    val updateSortOrder: (String) -> Unit = { next ->
        if (onSortOrderChange != null) {
            onSortOrderChange(next)
        } else {
            internalSortOrder = next
        }
    }

    val sortedItems = remember(displayCollection, contentMap, activeSortOrder, userProfile) {
        val baseList = displayCollection.contentIds
            .distinct()
            .mapNotNull { contentMap[it] }
            .filter { RoleUtils.isContentPermittedForUser(userProfile, it) }

        val ordered = when (activeSortOrder) {
            "reverse" -> baseList.reversed()
            "newest" -> baseList.sortedByDescending { it.order }
            "az" -> baseList.sortedBy { it.title.lowercase() }
            else -> baseList
        }

        // Float assigned & accessible content first matching web CollectionModal
        RoleUtils.sortAccessibleFirst(ordered, userProfile)
    }

    val shareUrl = remember(displayCollection.id, displayCollection.title) {
        val base = com.moviznow.app.util.MovizNowDomains.displayBaseUrl
        val id = displayCollection.id.lowercase()
        val t = displayCollection.title.lowercase()
        when {
            id == "trending" || id == "scroll_trending" || t == "trending" || t == "trending now" -> "$base?v=tr"
            id == "newly_added" || id == "scroll_newly_added" || t == "newly added" -> "$base?v=na"
            else -> "$base?c=${displayCollection.id}"
        }
    }

    AnimatedModalOverlay(
        visible = collection != null,
        onBackdropClick = onClose,
        style = ModalAnimationStyle.FULLSCREEN,
        dismissOnBackdropClick = false,
        backHandlerEnabled = isForeground
    ) { animateAndDismiss ->
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(collection, isForeground) {
            if (collection != null && isForeground) {
                kotlinx.coroutines.delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Glow Accent Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Emerald500)
                )

                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(22.dp)
                                .background(Emerald500, RoundedCornerShape(2.dp))
                        )
                        Column {
                            Text(
                                text = displayCollection.title,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val isTrendingOrNewlyAdded = displayCollection.id.contains("trending", ignoreCase = true) ||
                                    displayCollection.title.contains("trending", ignoreCase = true) ||
                                    displayCollection.id.contains("newly_added", ignoreCase = true) ||
                                    displayCollection.title.contains("newly added", ignoreCase = true)
                            if (displayCollection.description.isNotBlank() && !isTrendingOrNewlyAdded) {
                                Text(
                                    text = displayCollection.description,
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Sort Dropdown
                        var sortMenuExpanded by remember { mutableStateOf(false) }
                        Box {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(8.dp),
                                onClick = { sortMenuExpanded = true },
                                modifier = Modifier.tvFocusTarget(
                                    label = "Sort Collection",
                                    category = "SORT",
                                    actionHint = "OK • Open Menu",
                                    shape = RoundedCornerShape(8.dp)
                                )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = when (activeSortOrder) {
                                            "reverse" -> "Reverse"
                                            "az" -> "A-Z"
                                            "newest" -> "Newest"
                                            else -> "Default"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                listOf(
                                    "default" to "Default Order",
                                    "reverse" to "Reverse Order",
                                    "newest" to "Newest First",
                                    "az" to "A-Z"
                                ).forEach { (k, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label, fontSize = 12.sp) },
                                        onClick = {
                                            updateSortOrder(k)
                                            sortMenuExpanded = false
                                        },
                                        modifier = Modifier.tvFocusTarget(
                                            label = label,
                                            category = "SORT",
                                            actionHint = "OK • Select",
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                    )
                                }
                            }
                        }

                        // Share
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("MovizNow Collection", shareUrl)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Link copied to clipboard!", Toast.LENGTH_SHORT).show()

                                val sendIntent = Intent().apply {
                                    action = Intent.ACTION_SEND
                                    putExtra(Intent.EXTRA_TEXT, "Check out ${displayCollection.title} on MovizNow: $shareUrl")
                                    type = "text/plain"
                                }
                                try {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Collection"))
                                } catch (_: Exception) {}
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .tvFocusTarget(
                                    label = "Share Collection",
                                    category = "BUTTON",
                                    actionHint = "OK • Share",
                                    shape = CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Close
                        IconButton(
                            onClick = animateAndDismiss,
                            modifier = Modifier
                                .size(34.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusTarget(
                                    label = "Close Collection",
                                    category = "BUTTON",
                                    actionHint = "OK • Close",
                                    shape = CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

                // Content Grid
                if (sortedItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "No content in this collection",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    val responsiveLayout = com.moviznow.app.ui.components.rememberResponsiveCardLayout()
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(responsiveLayout.columnsPerRow),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .remoteStepScroll(gridState = gridState)
                    ) {
                        items(sortedItems, key = { it.id }, contentType = { "collection_modal_card" }) { item ->
                            ContentCard(
                                content = item,
                                onClick = {
                                    onContentClick(item.id)
                                },
                                fillWidth = true,
                                userProfile = userProfile,
                                isFavorite = favorites.contains(item.id),
                                isWatchLater = watchLater.contains(item.id),
                                isWatched = if (watchedSet.isNotEmpty()) watchedSet.contains(item.id) else watched.contains(item.id),
                                isRecentlyOpened = lastOpenedContentId == item.id,
                                onToggleFavorite = { onToggleFavorite(item.id) },
                                onToggleWatchLater = { onToggleWatchLater(item.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

