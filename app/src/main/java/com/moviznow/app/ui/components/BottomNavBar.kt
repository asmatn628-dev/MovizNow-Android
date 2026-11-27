package com.moviznow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Home : Screen("home", "Home", Icons.Default.Home)
    object Free : Screen("free", "Free", Icons.Default.PlayCircle)
    object Favorites : Screen("favorites", "Favorites", Icons.Default.Favorite)
    object WatchLater : Screen("watch_later", "Watchlist", Icons.Default.Bookmark)
    object Downloads : Screen("downloads", "Downloads", Icons.Default.Download)
    object More : Screen("more", "More", Icons.Default.Menu)
}

val bottomNavScreens = listOf(
    Screen.Home,
    Screen.Favorites,
    Screen.WatchLater,
    Screen.Downloads,
    Screen.More
)

@Composable
fun BottomNavBar(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    isVertical: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tvController = LocalTvFocusController.current
    val tabShape = RoundedCornerShape(14.dp)

    if (isVertical) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = modifier.fillMaxHeight()
        ) {
            Row(modifier = Modifier.fillMaxHeight()) {
                VerticalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    thickness = 0.5.dp,
                    modifier = Modifier.fillMaxHeight()
                )
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Vertical + WindowInsetsSides.End
                            )
                        )
                        .width(68.dp)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    bottomNavScreens.forEach { screen ->
                        val isSelected = currentRoute == screen.route
                        var isFocused by remember(screen.route) { mutableStateOf(false) }
                        val showTvFocus = isFocused && tvController.isRemoteMode
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusTarget(
                                    label = if (isSelected) "${screen.title} Tab (Active)" else "${screen.title} Tab",
                                    category = "TAB",
                                    actionHint = if (isSelected) "ACTIVE" else "OK • Switch",
                                    shape = tabShape,
                                    scaleOnFocus = 1.06f
                                )
                                .onFocusChanged { isFocused = it.isFocused }
                                .clip(tabShape)
                                .clickable { onNavigate(screen.route) }
                                .padding(vertical = 6.dp, horizontal = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) Emerald500 else androidx.compose.ui.graphics.Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = screen.icon,
                                    contentDescription = screen.title,
                                    tint = when {
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        showTvFocus -> Emerald400
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Text(
                                text = screen.title,
                                fontSize = 10.sp,
                                fontWeight = if (showTvFocus || isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                color = when {
                                    showTvFocus -> Emerald400
                                    isSelected -> Emerald500
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        return
    }

    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        modifier = modifier
    ) {
        bottomNavScreens.forEach { screen ->
            val isSelected = currentRoute == screen.route
            var isFocused by remember(screen.route) { mutableStateOf(false) }
            val showTvFocus = isFocused && tvController.isRemoteMode
            NavigationBarItem(
                selected = isSelected,
                onClick = { onNavigate(screen.route) },
                modifier = Modifier
                    .tvFocusTarget(
                        label = if (isSelected) "${screen.title} Tab (Active)" else "${screen.title} Tab",
                        category = "TAB",
                        actionHint = if (isSelected) "ACTIVE" else "OK • Switch",
                        shape = tabShape,
                        scaleOnFocus = 1.05f
                    )
                    .onFocusChanged { isFocused = it.isFocused },
                icon = {
                    Icon(
                        imageVector = screen.icon,
                        contentDescription = screen.title
                    )
                },
                label = {
                    Text(
                        text = screen.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (showTvFocus || isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (showTvFocus) Emerald400 else androidx.compose.ui.graphics.Color.Unspecified
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = Emerald500,
                    indicatorColor = Emerald500,
                    unselectedIconColor = if (showTvFocus) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = if (showTvFocus) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}
