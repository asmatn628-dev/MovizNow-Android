package com.moviznow.app.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

@Composable
fun HomeCategoryChips(
    selectedType: String,
    hasActiveFilters: Boolean,
    showCatalogFilters: Boolean,
    onSelectCategory: (String) -> Unit,
    onToggleFilters: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. All Catalog
            CategoryPill(
                label = "All Catalog",
                icon = Icons.Default.Explore,
                isSelected = selectedType.isEmpty() && !hasActiveFilters,
                onClick = {
                    onSelectCategory("")
                    onClearFilters()
                }
            )

            // 2. Movies
            CategoryPill(
                label = "Movies",
                icon = Icons.Default.Movie,
                isSelected = selectedType == "movie",
                onClick = { onSelectCategory("movie") }
            )

            // 3. Series
            CategoryPill(
                label = "Series",
                icon = Icons.Default.Tv,
                isSelected = selectedType == "series",
                onClick = { onSelectCategory("series") }
            )

            Spacer(modifier = Modifier.weight(1f))

            // 4. Filters Toggle
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val isFilterActiveOrOpen = hasActiveFilters || showCatalogFilters
            val activeFilterAmber = if (isDark) Color(0xFFF59E0B) else Color(0xFFB45309)
            Box(
                modifier = Modifier
                    .tvFocusTarget(
                        label = if (showCatalogFilters) "Hide Catalog Filters" else "Catalog Filters",
                        category = "FILTER",
                        actionHint = if (showCatalogFilters) "OK • Hide" else "OK • Open",
                        shape = RoundedCornerShape(12.dp),
                        scaleOnFocus = 1.06f
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isFilterActiveOrOpen) Color(0xFFF59E0B).copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                    )
                    .border(
                        1.dp,
                        if (isFilterActiveOrOpen) Color(0xFFF59E0B).copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                        RoundedCornerShape(12.dp)
                    )
                    .clickable(onClick = onToggleFilters)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Filters",
                        tint = if (isFilterActiveOrOpen) activeFilterAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Filters",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isFilterActiveOrOpen) activeFilterAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasActiveFilters) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activeFilterAmber)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPill(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val activeBrush = Brush.horizontalGradient(
        listOf(Emerald500, Emerald600)
    )

    Box(
        modifier = Modifier
            .tvFocusTarget(
                label = if (isSelected) "$label (Active)" else label,
                category = "TAB",
                actionHint = if (isSelected) "ACTIVE" else "OK • Select",
                shape = RoundedCornerShape(12.dp),
                scaleOnFocus = 1.06f
            )
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (isSelected) Modifier.background(activeBrush)
                else Modifier
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                        RoundedCornerShape(12.dp)
                    )
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
