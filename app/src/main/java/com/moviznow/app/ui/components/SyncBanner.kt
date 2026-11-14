package com.moviznow.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.data.updater.SyncStatus
import kotlinx.coroutines.delay

@Composable
fun SyncBanner(
    syncStatus: SyncStatus,
    languageManager: LanguageManager,
    onClearStatus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var visibleStatus by remember { mutableStateOf<SyncStatus>(SyncStatus.Idle) }

    LaunchedEffect(syncStatus) {
        if (syncStatus !is SyncStatus.Idle) {
            visibleStatus = syncStatus
        }

        when (syncStatus) {
            is SyncStatus.Syncing -> {
                // Safety timeout of 15 seconds for syncing state
                delay(15000L)
                if (visibleStatus is SyncStatus.Syncing) {
                    visibleStatus = SyncStatus.Idle
                    onClearStatus()
                }
            }
            is SyncStatus.Success, is SyncStatus.Error -> {
                // Auto-dismiss after 3 seconds for success or error states
                delay(3000L)
                visibleStatus = SyncStatus.Idle
                onClearStatus()
            }
            else -> {
                visibleStatus = SyncStatus.Idle
            }
        }
    }

    val isVisible = visibleStatus !is SyncStatus.Idle

    AnimatedVisibility(
        visible = isVisible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
    ) {
        val (bgColor, icon, iconColor, rawMessage) = when (val s = visibleStatus) {
            is SyncStatus.Syncing -> Quadruple(
                Color(0xFF2563EB),
                Icons.Default.Refresh,
                Color(0xFFBFDBFE),
                s.message
            )
            is SyncStatus.Success -> Quadruple(
                Color(0xFF059669),
                Icons.Default.CheckCircle,
                Color(0xFFA7F3D0),
                s.message
            )
            is SyncStatus.Error -> Quadruple(
                Color(0xFFE11D48),
                Icons.Default.Error,
                Color(0xFFFECDD3),
                s.message
            )
            else -> Quadruple(
                Color(0xFF27272A),
                Icons.Default.CheckCircle,
                Color(0xFFA7F3D0),
                "Data is up to date"
            )
        }

        val displayMessage = languageManager.t(rawMessage)

        val infiniteTransition = rememberInfiniteTransition(label = "SyncSpin")
        val rotation by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000, easing = LinearEasing)
            ),
            label = "SpinRotation"
        )

        Surface(
            shape = CircleShape,
            color = bgColor,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier
                        .size(18.dp)
                        .then(
                            if (visibleStatus is SyncStatus.Syncing) Modifier.rotate(rotation)
                            else Modifier
                        )
                )

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = displayMessage,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
