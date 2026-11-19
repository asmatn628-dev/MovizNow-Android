package com.moviznow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.moviznow.app.data.model.UserProfile

@Composable
fun AdminButtons(
    userProfile: UserProfile?,
    onNavigate: (String) -> Unit,
    isVertical: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (userProfile == null || userProfile.isGuest) return
    val role = userProfile.role.lowercase()

    val canAccessDashboard = role == "admin" || role == "owner"
    val canAccessContent = role == "manager" || role == "content_manager" || role == "admin" || role == "owner"
    val canAccessUsers = role == "user_manager" || role == "manager" || role == "admin" || role == "owner"

    if (!canAccessDashboard && !canAccessContent && !canAccessUsers) return

    val buttonsContent: @Composable () -> Unit = {
        if (canAccessDashboard) {
            Surface(
                shape = CircleShape,
                color = Color(0xFFA855F7).copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                IconButton(
                    onClick = { onNavigate("admin") },
                    modifier = Modifier.tvFocusTarget(
                        label = "Admin Dashboard",
                        category = "HEADER",
                        actionHint = "OK • Open",
                        shape = CircleShape,
                        scaleOnFocus = 1.12f
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Dashboard,
                        contentDescription = "Admin Dashboard",
                        tint = Color(0xFFC084FC),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (canAccessContent) {
            Surface(
                shape = CircleShape,
                color = Color(0xFF3B82F6).copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                IconButton(
                    onClick = { onNavigate("admin_content") },
                    modifier = Modifier.tvFocusTarget(
                        label = "Content Management",
                        category = "HEADER",
                        actionHint = "OK • Open",
                        shape = CircleShape,
                        scaleOnFocus = 1.12f
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = "Content Management",
                        tint = Color(0xFF60A5FA),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (canAccessUsers) {
            Surface(
                shape = CircleShape,
                color = Color(0xFF0EA5E9).copy(alpha = 0.15f),
                modifier = Modifier.size(36.dp)
            ) {
                IconButton(
                    onClick = { onNavigate("admin_users") },
                    modifier = Modifier.tvFocusTarget(
                        label = "User Management",
                        category = "HEADER",
                        actionHint = "OK • Open",
                        shape = CircleShape,
                        scaleOnFocus = 1.12f
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.People,
                        contentDescription = "User Management",
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if (isVertical) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = modifier
        ) {
            buttonsContent()
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = modifier
        ) {
            buttonsContent()
        }
    }
}
