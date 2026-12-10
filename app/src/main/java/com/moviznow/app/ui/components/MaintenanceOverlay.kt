package com.moviznow.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600

@Composable
fun MaintenanceOverlay(
    message: String,
    estimatedEndTime: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val scrimColor = MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
    val cardBg = MaterialTheme.colorScheme.surface
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val titleColor = MaterialTheme.colorScheme.onSurface
    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val amberAccent = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val amberBadgeBg = if (isDark) Color(0xFF27272A) else Color(0xFFFEF3C7)
    val amberBadgeText = if (isDark) Color(0xFFFCD34D) else Color(0xFF92400E)
    val btnBg = if (isDark) Emerald500 else Emerald600
    val btnFg = if (isDark) Color.Black else Color.White

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scrimColor)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = cardBg
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(amberAccent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Construction,
                        contentDescription = "Maintenance",
                        tint = amberAccent,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = "System Maintenance",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = if (message.isNotBlank()) message else "We are currently performing scheduled maintenance to improve your experience. MovizNow will be back online shortly.",
                    fontSize = 14.sp,
                    color = bodyColor,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                if (estimatedEndTime.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = amberBadgeBg,
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Text(
                            text = "Estimated Completion: $estimatedEndTime",
                            fontSize = 12.sp,
                            color = amberBadgeText,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onRefresh,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnBg,
                        contentColor = btnFg
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = btnFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Check Again",
                        fontWeight = FontWeight.Bold,
                        color = btnFg
                    )
                }
            }
        }
    }
}
