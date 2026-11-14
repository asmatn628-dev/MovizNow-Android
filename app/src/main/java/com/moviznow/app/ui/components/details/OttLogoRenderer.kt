package com.moviznow.app.ui.components.details

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object OttLogoRenderer {

    fun getSvgPath(platformKey: String): String? {
        val p = platformKey.lowercase().trim()
        return when {
            p.contains("netflix") -> "M5.398 0v.006c3.028 8.556 5.37 15.175 8.348 23.596 2.344.058 4.85.398 4.85.398V0h-4.82v17.52L8.796 0H5.398z"
            p.contains("amazon") || p.contains("prime") -> "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 14.5c-3.1 0-5.8-1.5-7.3-3.8.2-.2.5-.2.7 0 1.3 2 3.7 3.3 6.4 3.3 3.5 0 6.5-2.2 7.5-5.3.1-.3.4-.4.7-.3.3.1.4.4.3.7-1.2 3.6-4.7 6.1-8.7 6.1zm5.2-4.8c-.3-.2-.5-.6-.3-.9.1-.2.4-.2.6 0l1.2 1.2c.2.2.2.5 0 .7l-1.2 1.2c-.2.2-.5.2-.7 0-.2-.2-.2-.5 0-.7l.9-.9-.5-.6z"
            p.contains("disney") -> "M11.6 3.2C6.3 3.2 2 7.5 2 12.8s4.3 9.6 9.6 9.6 9.6-4.3 9.6-9.6S16.9 3.2 11.6 3.2zm3.8 13.8h-2.1v-3.7H9.2v-2.1h4.1V7.5h2.1v3.7h3.7v2.1h-3.7v3.7z"
            p.contains("apple") -> "M18.71 19.5c-.83 1.24-1.71 2.45-3.05 2.47-1.34.03-1.77-.79-3.29-.79-1.53 0-2 .77-3.27.82-1.31.05-2.3-1.32-3.14-2.53C4.25 17 2.94 12.45 4.7 9.39c.87-1.52 2.43-2.48 4.12-2.51 1.28-.02 2.5.87 3.29.87.78 0 2.26-1.07 3.81-.91.65.03 2.47.26 3.64 1.98-.09.06-2.17 1.28-2.15 3.81.03 3.02 2.65 4.03 2.68 4.04-.03.07-.42 1.44-1.38 2.83M15.97 6.84c.64-.78 1.08-1.87.96-2.96-1.01.04-2.22.68-2.88 1.45-.58.68-1.09 1.77-.95 2.84 1.12.09 2.24-.55 2.87-1.33"
            p.contains("hbo") || p.contains("max") -> "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-5 6h2.5v3H12V8h2.5v8H12v-3H9.5v3H7V8z"
            p.contains("hulu") -> "M19.5 8.25h-3.375v4.5c0 .938-.75 1.688-1.688 1.688s-1.688-.75-1.688-1.688v-4.5H9.375v5.063c0 2.484 2.016 4.5 4.5 4.5 2.016 0 3.75-1.313 4.313-3.094h.094v2.906H21.75V8.25h-2.25zM4.5 8.25H2.25v9.563H4.5V13.5h3.375V8.25H5.625v3.375H4.5V8.25z"
            p.contains("paramount") -> "M12 2L4 18h16L12 2zm0 5l4.5 9h-9L12 7z"
            p.contains("peacock") -> "M12 2L15 8.5L22 9.5L17 14.5L18.5 21.5L12 18L5.5 21.5L7 14.5L2 9.5L9 8.5L12 2Z"
            p.contains("jiocinema") || p.contains("jio") -> "M12 0C5.373 0 0 5.373 0 12s5.373 12 12 12 12-5.373 12-12S18.627 0 12 0zm3.328 17.067h-2.12v-6.9h2.12v6.9zm-1.06-7.833a1.23 1.23 0 1 1 0-2.46 1.23 1.23 0 0 1 0 2.46zM8.732 17.067H6.612V6.933h2.12v10.134z"
            p.contains("zee5") || p.contains("zee") -> "M4 3h16v4.5H9.5v3.2h6.8c2.6 0 4.7 2.1 4.7 4.75v3.8c0 2.6-2.1 4.75-4.7 4.75H4v-4.5h12.3c.2 0 .4-.2.4-.4v-3.8c0-.2-.2-.4-.4-.4H4V3z"
            p.contains("youtube") -> "M23.498 6.186a3.016 3.016 0 0 0-2.122-2.136C19.505 3.545 12 3.545 12 3.545s-7.505 0-9.377.505A3.017 3.017 0 0 0 .502 6.186C0 8.07 0 12 0 12s0 3.93.502 5.814a3.016 3.016 0 0 0 2.122 2.136c1.871.505 9.376.505 9.376.505s7.505 0 9.377-.505a3.015 3.015 0 0 0 2.122-2.136C24 15.93 24 12 24 12s0-3.93-.502-5.814zM9.545 15.568V8.432L15.818 12l-6.273 3.568z"
            p.contains("hotstar") -> "M12 1.5l2.9 6.2 6.8.8-5.1 4.7 1.4 6.7-5.9-3.3-5.9 3.3 1.4-6.7-5.1-4.7 6.8-.8z"
            p.contains("sonyliv") || p.contains("sony") -> "M2 7h20v10H2V7zm2 2v6h16V9H4zm3 1.5h10v3H7v-3z"
            p.contains("crunchyroll") -> "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 14.5c-3.1 0-5.8-1.5-7.3-3.8.2-.2.5-.2.7 0 1.3 2 3.7 3.3 6.4 3.3 3.5 0 6.5-2.2 7.5-5.3.1-.3.4-.4.7-.3.3.1.4.4.3.7-1.2 3.6-4.7 6.1-8.7 6.1z"
            p.contains("starz") -> "M2 4h4v16H2V4zm6 0h4.5l3.5 6 3.5-6H22v16h-4v-8.5l-4 7h-2l-4-7V20H8V4z"
            p.contains("tubi") -> "M2 4h20v4H14v12h-4V8H2V4z"
            p.contains("plex") -> "M4 4h7l5 8-5 8H4l5-8-5-8zm9 0h7l-5 8 5 8h-7l5-8-5-8z"
            p.contains("viki") || p.contains("rakuten") -> "M2 4h6c3.3 0 6 2.7 6 6s-2.7 6-6 6H5v4H2V4zm3 3v6h3c1.7 0 3-1.3 3-3s-1.3-3-3-3H5zm11 3l4 10h-3.5l-1-2.5h-3L11.5 20H8l4.5-10H16z"
            p.contains("aha") -> "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2.5 5.5c.8 0 1.5.7 1.5 1.5v6c0 .8-.7 1.5-1.5 1.5S8 15.8 8 15V9c0-.8.7-1.5 1.5-1.5zm5 0c.8 0 1.5.7 1.5 1.5v6c0 .8-.7 1.5-1.5 1.5s-1.5-.7-1.5-1.5V9c0-.8.7-1.5 1.5-1.5zM9.5 10v4l3.5-2-3.5-2z"
            p.contains("hoichoi") -> "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2.5 13.5v-7l6 3.5-6 3.5z"
            p.contains("sun nxt") || p.contains("sunnxt") -> "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-1 14.5v-9l7 4.5-7 4.5z"
            p.contains("fox") -> "M3 5h18v3.5H7v3h12v3.5H7v5H3V5z"
            else -> null
        }
    }
}

@Composable
fun OttLogoIcon(
    platformKey: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 12.dp
) {
    val svgPathString = remember(platformKey) {
        if (platformKey.isNullOrBlank()) null else OttLogoRenderer.getSvgPath(platformKey)
    }

    if (svgPathString != null) {
        val parsedPath = remember(svgPathString) {
            try {
                PathParser().parsePathString(svgPathString).toPath()
            } catch (e: Exception) {
                null
            }
        }

        if (parsedPath != null) {
            Canvas(modifier = modifier.size(size)) {
                val scaleX = this.size.width / 24f
                val scaleY = this.size.height / 24f
                scale(scaleX, scaleY, pivot = Offset.Zero) {
                    drawPath(path = parsedPath, brush = SolidColor(tint))
                }
            }
            return
        }
    }

    Icon(
        imageVector = Icons.Default.Tv,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size)
    )
}
