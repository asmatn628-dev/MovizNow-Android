package com.moviznow.app.ui.components.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScrollingBanner(
    text: String,
    modifier: Modifier = Modifier
) {
    if (text.isBlank()) return

    val cleanText = remember(text) { text.trim() }
    if (cleanText.isEmpty()) return

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Matches web ScrollingBanner.tsx:
    // bg-emerald-500/10 dark:bg-emerald-950/80 border-b border-emerald-500/20 py-2
    val bgColor = if (isDark) {
        Color(0xFF022C22).copy(alpha = 0.85f) // dark:bg-emerald-950/80
    } else {
        Color(0xFF10B981).copy(alpha = 0.12f) // bg-emerald-500/10
    }
    val borderColor = Color(0xFF10B981).copy(alpha = 0.25f) // border-emerald-500/20
    val dotColor = if (isDark) Color(0xFF34D399) else Color(0xFF10B981) // bg-emerald-500 dark:bg-emerald-400
    val textColor = if (isDark) Color(0xFF6EE7B7) else Color(0xFF047857) // text-emerald-700 dark:text-emerald-300

    // Ensure enough repetitions so even short announcements fill wide screens without visual gaps
    val repeatCount = remember(cleanText) {
        maxOf(4, ceil(80.0 / cleanText.length.coerceAtLeast(1)).toInt())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .graphicsLayer {
                    clip = true
                }
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        clip = true
                    }
                    .basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 1000,
                        repeatDelayMillis = 0,
                        spacing = MarqueeSpacing(40.dp),
                        velocity = 40.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 40.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = cleanText,
                        color = textColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        HorizontalDivider(
            color = borderColor,
            thickness = 1.dp
        )
    }
}
