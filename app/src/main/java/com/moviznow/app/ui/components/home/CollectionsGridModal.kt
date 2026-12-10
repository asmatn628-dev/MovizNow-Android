package com.moviznow.app.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.foundation.shape.CircleShape
import com.moviznow.app.data.model.CollectionItem
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.ui.components.AnimatedModalOverlay
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Zinc800

@Composable
fun CollectionsGridModal(
    isOpen: Boolean,
    onClose: () -> Unit,
    collections: List<CollectionItem>,
    contentMap: Map<String, ContentItem>,
    onSelectCollection: (CollectionItem) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    isForeground: Boolean = true
) {
    AnimatedModalOverlay(
        visible = isOpen,
        onBackdropClick = onClose,
        style = ModalAnimationStyle.FULLSCREEN,
        backdropColor = Color.Black.copy(alpha = 0.72f),
        dismissOnBackdropClick = true,
        backHandlerEnabled = isForeground
    ) { animateAndDismiss ->
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(isOpen, isForeground) {
            if (isOpen && isForeground) {
                kotlinx.coroutines.delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .safeDrawingPadding()
                .fillMaxHeight(if (isLandscape) 0.94f else 0.85f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(0.6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = if (isLandscape) 12.dp else 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isLandscape) 36.dp else 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF9333EA).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = Color(0xFFC084FC),
                                modifier = Modifier.size(if (isLandscape) 20.dp else 22.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "All Collections",
                                fontSize = if (isLandscape) 16.sp else 18.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Browse Curated Collections",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = animateAndDismiss,
                        modifier = Modifier
                            .size(36.dp)
                            .focusRequester(closeFocusRequester)
                            .tvFocusTarget(
                                label = "Close All Collections",
                                category = "BUTTON",
                                actionHint = "OK • Close",
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                    thickness = 0.5.dp
                )

                // Collections Grid
                val uniqueCollections = remember(collections) { collections.distinctBy { it.id } }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = if (isLandscape) 200.dp else 240.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .remoteStepScroll(gridState = gridState)
                ) {
                    items(uniqueCollections, key = { it.id }) { collection ->
                        val posterUrl = collection.contentIds
                            .firstNotNullOfOrNull { contentMap[it]?.posterUrl.takeIf { p -> !p.isNullOrBlank() } }
                            ?: ""

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .tvFocusTarget(
                                    label = collection.title,
                                    category = "COLLECTION",
                                    actionHint = "OK • Open Collection",
                                    shape = RoundedCornerShape(16.dp),
                                    scaleOnFocus = 1.03f
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(Zinc800)
                                .border(0.6.dp, Color(0xFF9333EA).copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                .clickable {
                                    onSelectCollection(collection)
                                    onClose()
                                }
                        ) {
                            if (posterUrl.isNotEmpty()) {
                                val context = LocalContext.current
                                val imageRequest = remember(posterUrl) {
                                    com.moviznow.app.ui.components.buildPosterImageRequest(context, posterUrl, isSmall = false)
                                }
                                AsyncImage(
                                    model = imageRequest,
                                    contentDescription = collection.title,
                                    contentScale = ContentScale.Crop,
                                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.6f),
                                                Color.Black.copy(alpha = 0.95f)
                                            )
                                        )
                                    )
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    color = Color(0xFF9333EA).copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFF9333EA).copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = "Collection",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color(0xFFE9D5FF),
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }

                                Text(
                                    text = collection.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (collection.description.isNotBlank()) {
                                    Text(
                                        text = collection.description,
                                        fontSize = 11.sp,
                                        color = Color(0xFFD4D4D8),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
