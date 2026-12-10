package com.moviznow.app.ui.components.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.util.ContentFormatters

private val OttBadgeShape = RoundedCornerShape(6.dp)
private val OttCompactTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None
    )
)

@Composable
fun OttBadge(
    platform: String?,
    modifier: Modifier = Modifier,
    isSmall: Boolean = false,
    showName: Boolean = true,
    showIcon: Boolean = false
) {
    val exactLabel = remember(platform) { platform?.trim().orEmpty() }
    if (exactLabel.isEmpty()) return
    val config = remember(exactLabel) { ContentFormatters.getOttBadgeConfig(exactLabel) } ?: return

    val bgColor = remember(config.primaryColorHex) { Color(config.primaryColorHex) }
    val textColor = remember(config.textColorHex) { Color(config.textColorHex) }
    val borderColor = remember(config.textColorHex) { textColor.copy(alpha = 0.28f) }

    Box(
        modifier = modifier
            .wrapContentSize()
            .background(bgColor, OttBadgeShape)
            .border(0.5.dp, borderColor, OttBadgeShape)
            .padding(
                horizontal = if (isSmall) 6.dp else 8.dp,
                vertical = if (isSmall) 2.5.dp else 3.5.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.wrapContentSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showIcon) {
                OttLogoIcon(
                    platformKey = config.key,
                    tint = textColor,
                    size = if (isSmall) 9.dp else 11.dp,
                    modifier = Modifier.padding(end = if (showName) 3.5.dp else 0.dp)
                )
            }
            if (showName) {
                Text(
                    text = exactLabel,
                    color = textColor,
                    fontSize = if (isSmall) 8.sp else 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = OttCompactTextStyle
                )
            }
        }
    }
}


