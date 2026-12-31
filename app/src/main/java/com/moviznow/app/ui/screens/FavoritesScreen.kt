package com.moviznow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

@Composable
fun FavoritesScreen(
    favoriteItems: List<ContentItem>,
    onContentClick: (String) -> Unit,
    onExploreClick: () -> Unit,
    onBackClick: () -> Unit,
    userProfile: UserProfile? = null,
    gridState: LazyGridState = rememberLazyGridState(),
    lastOpenedContentId: String? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val sortedFavorites = remember(favoriteItems, userProfile) {
        RoleUtils.sortAccessibleFirst(favoriteItems.distinctBy { it.id }, userProfile)
    }
    val responsiveLayout = com.moviznow.app.ui.components.rememberResponsiveCardLayout()

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(responsiveLayout.columnsPerRow),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .remoteStepScroll(gridState = gridState, stepDp = 180.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Scrollable Title Row (zero gap below AppHeader)
        item(
            key = "favorites_title_row",
            span = { GridItemSpan(maxLineSpan) },
            contentType = "header"
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(36.dp)
                            .tvFocusTarget(
                                label = "Back",
                                category = "BUTTON",
                                actionHint = "OK • Back",
                                shape = CircleShape,
                                scaleOnFocus = 1.12f
                            )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Favorites",
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Scrollable Hero Banner
        item(
            key = "favorites_hero_banner",
            span = { GridItemSpan(maxLineSpan) },
            contentType = "hero_banner"
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFFEF4444).copy(alpha = 0.18f),
                                    Color(0xFFF43F5E).copy(alpha = 0.05f)
                                )
                            )
                        )
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFEF4444).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "PERSONAL COLLECTION",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFFEF4444),
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Your Favorite Movies & Shows",
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        if (sortedFavorites.isEmpty()) {
            item(
                key = "favorites_empty_state",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "empty_state"
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFEF4444).copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FavoriteBorder,
                                    contentDescription = null,
                                    tint = Color(0xFFEF4444),
                                    modifier = Modifier.size(36.dp)
                                )
                            }

                            Text(
                                text = "Your Favorites List is Empty",
                                fontWeight = FontWeight.Black,
                                fontSize = 18.sp,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = "Tap the heart icon on any movie or web series to save it here for quick access anytime.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                onClick = onExploreClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                                modifier = Modifier.tvFocusTarget(
                                    label = "Explore Movies & Series",
                                    category = "BUTTON",
                                    actionHint = "OK • Explore",
                                    shape = RoundedCornerShape(14.dp),
                                    scaleOnFocus = 1.05f
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Explore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Explore Movies & Series",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        } else {
            items(
                items = sortedFavorites,
                key = { it.id },
                contentType = { "content_card" }
            ) { item ->
                ContentCard(
                    content = item,
                    onClick = { onContentClick(item.id) },
                    fillWidth = true,
                    userProfile = userProfile,
                    isFavorite = true,
                    isWatched = userProfile?.watched?.any { w -> w == item.id || w.startsWith("${item.id},") } == true,
                    isRecentlyOpened = lastOpenedContentId == item.id
                )
            }
        }
    }
}
