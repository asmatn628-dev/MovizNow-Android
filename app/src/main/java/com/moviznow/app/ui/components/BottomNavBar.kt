package com.moviznow.app.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Home : Screen("home", "Home", Icons.Default.Home)
    object Free : Screen("free", "Free", Icons.Default.PlayCircle)
    object Favorites : Screen("favorites", "Favorites", Icons.Default.Favorite)
    object WatchLater : Screen("watch_later", "Watchlist", Icons.Default.Bookmark)
    object More : Screen("more", "More", Icons.Default.Menu)
}

val bottomNavScreens = listOf(
    Screen.Home,
    Screen.Favorites,
    Screen.WatchLater,
    Screen.More
)

@Composable
fun BottomNavBar(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tvController = LocalTvFocusController.current
    val tabShape = RoundedCornerShape(14.dp)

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
                        text = if (showTvFocus && !isSelected) "▶ ${screen.title}" else screen.title,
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
