package com.moviznow.app.ui.components.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moviznow.app.data.model.CollectionItem
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.ui.components.buildPosterImageRequest
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Zinc800

private val CuratedCardShape = RoundedCornerShape(16.dp)
private val CuratedBadgeShape = RoundedCornerShape(6.dp)
private val CuratedScrimBrush = Brush.verticalGradient(
    listOf(
        Color.Transparent,
        Color.Black.copy(alpha = 0.4f),
        Color.Black.copy(alpha = 0.95f)
    )
)
private val CuratedPurple = Color(0xFF9333EA)
private val CuratedBorderColor = CuratedPurple.copy(alpha = 0.3f)
private val CuratedBadgeBg = CuratedPurple.copy(alpha = 0.3f)
private val CuratedBadgeBorder = BorderStroke(1.dp, CuratedPurple.copy(alpha = 0.5f))

@Composable
fun CuratedCollectionsOverview(
    collections: List<CollectionItem>,
    contentMap: Map<String, ContentItem>,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit,
    onSelectCollection: (CollectionItem) -> Unit,
    onViewAll: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState()
) {
    if (collections.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CuratedPurple.copy(alpha = 0.15f))
                        .border(1.dp, CuratedPurple.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color(0xFFC084FC),
                        modifier = Modifier.size(18.dp)
                    )
                }

                Text(
                    text = "Curated Collections",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier
                    .size(32.dp)
                    .tvFocusTarget(
                        label = if (isVisible) "Collapse Curated Collections" else "Expand Curated Collections",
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

        // Horizontal LazyRow Carousel
        if (isVisible) {
            val context = LocalContext.current
            val uniqueCollections = remember(collections) { collections.distinctBy { it.id } }
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(
                    items = uniqueCollections,
                    key = { it.id },
                    contentType = { "curated_collection_card" }
                ) { collection ->
                    val posterUrl = remember(collection.id, contentMap) {
                        collection.contentIds
                            .firstNotNullOfOrNull { contentMap[it]?.posterUrl?.takeIf { p -> p.isNotBlank() } }
                            ?: ""
                    }
                    val onCardClick = remember(collection, onSelectCollection) {
                        { onSelectCollection(collection) }
                    }

                    Box(
                        modifier = Modifier
                            .width(160.dp)
                            .height(220.dp)
                            .tvFocusTarget(
                                label = collection.title,
                                category = "COLLECTION",
                                actionHint = "OK • Explore",
                                shape = CuratedCardShape,
                                scaleOnFocus = 1.04f
                            )
                            .clip(CuratedCardShape)
                            .background(Zinc800)
                            .border(1.dp, CuratedBorderColor, CuratedCardShape)
                            .clickable(onClick = onCardClick)
                    ) {
                        if (posterUrl.isNotEmpty()) {
                            val req = remember(posterUrl) {
                                buildPosterImageRequest(context, posterUrl, isSmall = false)
                            }
                            AsyncImage(
                                model = req,
                                contentDescription = collection.title,
                                contentScale = ContentScale.Crop,
                                filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Gradient Scrim
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(CuratedScrimBrush)
                        )

                        // Collection Content Details
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                color = CuratedBadgeBg,
                                shape = CuratedBadgeShape,
                                border = CuratedBadgeBorder
                            ) {
                                Text(
                                    text = "COLLECTION",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color(0xFFE9D5FF),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            Text(
                                text = collection.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (collection.description.isNotBlank()) {
                                Text(
                                    text = collection.description,
                                    fontSize = 10.5.sp,
                                    color = Color(0xFFD4D4D8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Trailing "All Collections" card matching web (collections.length > 3)
                if (collections.size > 3) {
                    item(key = "all_collections_card", contentType = "view_all_card") {
                        Box(
                            modifier = Modifier
                                .width(100.dp)
                                .height(220.dp)
                                .tvFocusTarget(
                                    label = "All Curated Collections (${collections.size})",
                                    category = "COLLECTION",
                                    actionHint = "OK • View All",
                                    shape = CuratedCardShape,
                                    scaleOnFocus = 1.04f
                                )
                                .clip(CuratedCardShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .border(1.dp, CuratedBorderColor, CuratedCardShape)
                                .clickable(onClick = onViewAll),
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
                                        .background(CuratedPurple.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowForward,
                                        contentDescription = "View All Collections",
                                        tint = Color(0xFFC084FC),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "All Collections",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC084FC)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
