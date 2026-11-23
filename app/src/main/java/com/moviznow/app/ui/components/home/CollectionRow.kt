package com.moviznow.app.ui.components.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.tvFocusTarget
import kotlinx.coroutines.delay

@Composable
fun CollectionRow(
    title: String,
    description: String? = null,
    icon: ImageVector,
    iconTint: Color = Color(0xFFEC4899),
    iconBackground: Color = Color(0xFFEC4899).copy(alpha = 0.15f),
    items: List<ContentItem>,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit,
    onContentClick: (String) -> Unit,
    favorites: Set<String>,
    watchLater: Set<String>,
    watched: List<String>,
    onToggleFavorite: (String) -> Unit,
    onToggleWatchLater: (String) -> Unit,
    onViewAllClick: () -> Unit,
    modifier: Modifier = Modifier,
    userProfile: UserProfile? = null,
    scrollKey: String = "",
    listState: LazyListState = rememberLazyListState(),
    watchedSet: Set<String> = emptySet(),
    lastOpenedContentId: String? = null
) {
    if (items.isEmpty()) return

    val context = LocalContext.current
    var isCopied by remember { mutableStateOf(false) }
    LaunchedEffect(isCopied) {
        if (isCopied) {
            delay(2000)
            isCopied = false
        }
    }

    val shareUrl = remember(scrollKey, title) {
        when {
            scrollKey.contains("trending", ignoreCase = true) || title.contains("trending", ignoreCase = true) -> "https://MovizNow.com?v=tr"
            scrollKey.contains("newly", ignoreCase = true) || title.contains("newly", ignoreCase = true) -> "https://MovizNow.com?v=na"
            scrollKey.isNotBlank() -> "https://MovizNow.com?c=$scrollKey"
            else -> "https://MovizNow.com"
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        // Row Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(iconBackground)
                        .border(1.dp, iconTint.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!description.isNullOrBlank()) {
                        Text(
                            text = description,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Direct Share Button matching web CollectionRow
                IconButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = ClipData.newPlainText("MovizNow Collection", shareUrl)
                        clipboard.setPrimaryClip(clip)
                        isCopied = true
                        Toast.makeText(context, "Link copied to clipboard!", Toast.LENGTH_SHORT).show()

                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, "Check out $title on MovizNow: $shareUrl")
                            type = "text/plain"
                        }
                        try {
                            context.startActivity(Intent.createChooser(sendIntent, "Share $title"))
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier
                        .size(32.dp)
                        .tvFocusTarget(
                            label = "Share $title",
                            category = "ACTION",
                            actionHint = "OK • Share",
                            shape = CircleShape,
                            scaleOnFocus = 1.14f
                        )
                ) {
                    if (isCopied) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Copied",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share Collection",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                TextButton(
                    onClick = onViewAllClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.tvFocusTarget(
                        label = "View All • $title",
                        category = "BUTTON",
                        actionHint = "OK • View All",
                        shape = RoundedCornerShape(10.dp),
                        scaleOnFocus = 1.06f
                    )
                ) {
                    Text(
                        text = "View All",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = iconTint
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.Default.ArrowForward,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(13.dp)
                    )
                }

                IconButton(
                    onClick = onToggleVisibility,
                    modifier = Modifier
                        .size(32.dp)
                        .tvFocusTarget(
                            label = if (isVisible) "Collapse $title" else "Expand $title",
                            category = "ACTION",
                            actionHint = if (isVisible) "OK • Hide" else "OK • Show",
                            shape = CircleShape,
                            scaleOnFocus = 1.14f
                        )
                ) {
                    Icon(
                        imageVector = if (isVisible) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isVisible) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Horizontal LazyRow: takes first 5 items matching web
        if (isVisible) {
            val previewItems = remember(items) { items.distinctBy { it.id }.take(5) }
            val density = LocalDensity.current
            val cardHeightsPx = remember(previewItems) { mutableStateMapOf<String, Int>() }
            val maxCardHeightPx = cardHeightsPx.values.maxOrNull() ?: 0
            val viewAllContainerHeight = remember(maxCardHeightPx, density) {
                if (maxCardHeightPx > 0) {
                    with(density) { maxCardHeightPx.toDp() }.coerceAtLeast(180.dp)
                } else {
                    340.dp
                }
            }
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                items(
                    items = previewItems,
                    key = { it.id },
                    contentType = { "content_card" }
                ) { item ->
                    val onItemClick = remember(item.id, onContentClick) { { onContentClick(item.id) } }
                    val onItemFav = remember(item.id, onToggleFavorite) { { onToggleFavorite(item.id) } }
                    val onItemWatchLater = remember(item.id, onToggleWatchLater) { { onToggleWatchLater(item.id) } }
                    ContentCard(
                        content = item,
                        onClick = onItemClick,
                        userProfile = userProfile,
                        isSmall = false,
                        isFavorite = favorites.contains(item.id),
                        isWatchLater = watchLater.contains(item.id),
                        isWatched = if (watchedSet.isNotEmpty()) watchedSet.contains(item.id) else watched.contains(item.id),
                        isRecentlyOpened = lastOpenedContentId == item.id,
                        onToggleFavorite = onItemFav,
                        onToggleWatchLater = onItemWatchLater,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && cardHeightsPx[item.id] != size.height) {
                                cardHeightsPx[item.id] = size.height
                            }
                        }
                    )
                }

                // Trailing "View All" Card when more than 5 items (vertically centered against content cards)
                if (items.size > 5) {
                    item(key = "collection_view_all_card", contentType = "view_all_card") {
                        Box(
                            modifier = Modifier.height(viewAllContainerHeight),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(100.dp)
                                    .height(180.dp)
                                    .tvFocusTarget(
                                        label = "View All • $title (${items.size})",
                                        category = "COLLECTION",
                                        actionHint = "OK • View All",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.04f
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .border(
                                        1.dp,
                                        iconTint.copy(alpha = 0.4f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable(onClick = onViewAllClick)
                                    .testTag("collection_view_all_card"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(iconTint.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ArrowForward,
                                            contentDescription = "View All",
                                            tint = iconTint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Text(
                                        text = "View All",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = iconTint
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

