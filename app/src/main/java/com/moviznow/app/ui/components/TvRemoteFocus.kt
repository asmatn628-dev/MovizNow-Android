package com.moviznow.app.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.moviznow.app.ui.theme.Emerald400
import com.moviznow.app.ui.theme.Emerald500
import kotlinx.coroutines.launch

@Immutable
data class TvFocusedElement(
    val label: String,
    val category: String = "BUTTON",
    val actionHint: String = "OK",
    val token: Long = 0L
)

fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val pm = context.packageManager
    val hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    @Suppress("DEPRECATION")
    val hasTelevision = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
    return isTvMode || hasLeanback || hasTelevision
}

@Stable
class TvFocusController(
    val isTvDevice: Boolean
) {
    var isRemoteMode by mutableStateOf(isTvDevice)
        private set

    var activeFocus by mutableStateOf<TvFocusedElement?>(null)
        private set

    var lastDirectionArrow by mutableStateOf("")
        private set

    private var tokenCounter = 1L

    fun allocateToken(): Long = tokenCounter++

    fun registerFocus(
        token: Long,
        label: String,
        category: String = "BUTTON",
        actionHint: String = "OK"
    ) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        activeFocus = TvFocusedElement(
            label = clean,
            category = category.trim().uppercase(),
            actionHint = actionHint,
            token = token
        )
    }

    fun clearFocusIfMatches(token: Long) {
        if (activeFocus?.token == token) {
            activeFocus = null
        }
    }

    fun onDpadKeyEvent(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                isRemoteMode = true
                lastDirectionArrow = "▲"
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                isRemoteMode = true
                lastDirectionArrow = "▼"
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                isRemoteMode = true
                lastDirectionArrow = "◄"
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                isRemoteMode = true
                lastDirectionArrow = "►"
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_TAB -> {
                isRemoteMode = true
                lastDirectionArrow = "●"
            }
        }
    }

    fun onTouchInteraction() {
        if (!isTvDevice && isRemoteMode) {
            isRemoteMode = false
            activeFocus = null
            lastDirectionArrow = ""
        }
    }
}

val LocalTvFocusController = staticCompositionLocalOf {
    TvFocusController(isTvDevice = false)
}

/**
 * Global IndicationNodeFactory that preserves standard Material 3 ripples while automatically
 * drawing a crisp high-contrast TV remote focus ring on every clickable/focusable element in
 * the app whenever TV or D-pad navigation is active.
 */
class TvFocusIndication(
    private val controller: TvFocusController
) : IndicationNodeFactory {

    private val rippleFactory = ripple()

    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return TvFocusIndicationNode(
            interactionSource = interactionSource,
            controller = controller,
            rippleFactory = rippleFactory
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TvFocusIndication) return false
        return controller === other.controller
    }

    override fun hashCode(): Int = System.identityHashCode(controller)
}

private class TvFocusIndicationNode(
    private val interactionSource: InteractionSource,
    private val controller: TvFocusController,
    rippleFactory: IndicationNodeFactory
) : DelegatingNode(), DrawModifierNode {

    private var isFocused = false

    init {
        delegate(rippleFactory.create(interactionSource))
    }

    override fun onAttach() {
        coroutineScope.launch {
            var focusCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focusCount++
                    is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                }
                val nowFocused = focusCount > 0
                if (nowFocused != isFocused) {
                    isFocused = nowFocused
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isFocused && controller.isRemoteMode) {
            val strokePx = 2.5.dp.toPx()
            val inset = strokePx / 2f
            val corner = minOf(12.dp.toPx(), minOf(size.width, size.height) / 3f)
            val cornerRadius = CornerRadius(corner, corner)
            drawRoundRect(
                color = Emerald400.copy(alpha = 0.14f),
                cornerRadius = cornerRadius
            )
            drawRoundRect(
                color = Emerald400,
                topLeft = Offset(inset, inset),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f)
                ),
                cornerRadius = cornerRadius,
                style = Stroke(width = strokePx)
            )
        }
    }
}

/**
 * Attaches a live TV remote focus label, high-contrast focus ring, and subtle GPU scale pop
 * to any button, tab, chip, or card. Place BEFORE `.clickable(...)` or pass directly to
 * Material buttons (`IconButton`, `Button`, `OutlinedButton`, `TextButton`, `NavigationBarItem`).
 */
fun Modifier.tvFocusTarget(
    label: String,
    category: String = "BUTTON",
    actionHint: String = "OK",
    shape: Shape = RoundedCornerShape(12.dp),
    scaleOnFocus: Float = 1.04f,
    highlightColor: Color = Emerald400,
    showBorder: Boolean = true
): Modifier = composed {
    val controller = LocalTvFocusController.current
    val token = remember { controller.allocateToken() }
    var isFocused by remember { mutableStateOf(false) }

    DisposableEffect(token) {
        onDispose {
            controller.clearFocusIfMatches(token)
        }
    }

    LaunchedEffect(isFocused, label, category, actionHint) {
        if (isFocused) {
            controller.registerFocus(
                token = token,
                label = label,
                category = category,
                actionHint = actionHint
            )
        }
    }

    val showTvHighlight = isFocused && controller.isRemoteMode
    val scale by animateFloatAsState(
        targetValue = if (showTvHighlight) scaleOnFocus else 1f,
        animationSpec = spring(stiffness = 520f),
        label = "TvFocusScale"
    )

    this
        .zIndex(if (showTvHighlight) 4f else 0f)
        .graphicsLayer {
            if (scale != 1f) {
                scaleX = scale
                scaleY = scale
            }
        }
        .onFocusChanged { state ->
            val nowFocused = state.isFocused
            isFocused = nowFocused
            if (nowFocused) {
                controller.registerFocus(
                    token = token,
                    label = label,
                    category = category,
                    actionHint = actionHint
                )
            } else {
                controller.clearFocusIfMatches(token)
            }
        }
        .then(
            if (showTvHighlight && showBorder) {
                Modifier
                    .border(2.5.dp, highlightColor, shape)
                    .border(1.dp, Color.White.copy(alpha = 0.85f), shape)
            } else {
                Modifier
            }
        )
}

/**
 * Floating, non-focusable TV Remote Focus HUD displayed at the top of the viewport whenever
 * navigating with Up/Down/Left/Right on Android TV or a remote/D-pad. Updates immediately
 * as focus moves across buttons, tabs, chips, and cards.
 */
@Composable
fun TvFocusLabelHud(
    controller: TvFocusController,
    modifier: Modifier = Modifier
) {
    val active = controller.activeFocus
    var lastActive by remember { mutableStateOf<TvFocusedElement?>(null) }
    if (active != null) {
        lastActive = active
    }
    val visible = controller.isRemoteMode && active != null

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 2 },
        modifier = modifier.zIndex(100f)
    ) {
        val current = lastActive ?: return@AnimatedVisibility
        Surface(
            shape = RoundedCornerShape(50),
            color = Color(0xFF09090B).copy(alpha = 0.94f),
            border = BorderStroke(1.5.dp, Emerald400.copy(alpha = 0.85f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Remote indicator dot + icon
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Emerald500.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SettingsRemote,
                        contentDescription = null,
                        tint = Emerald400,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Category Pill (TAB, HEADER, MOVIE, SERIES, FILTER, BUTTON, etc.)
                if (current.category.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Emerald500)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = current.category,
                            color = Color.Black,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            maxLines = 1
                        )
                    }
                }

                // Live focused label transitioning smoothly as Up/Down/Left/Right is pressed
                AnimatedContent(
                    targetState = current.label,
                    transitionSpec = {
                        fadeIn(tween(90)) togetherWith fadeOut(tween(70))
                    },
                    modifier = Modifier.weight(1f, fill = false),
                    label = "TvFocusHudLabel"
                ) { labelText ->
                    Text(
                        text = labelText,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Direction indicator + OK action hint pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (controller.lastDirectionArrow.isNotEmpty()) {
                        Text(
                            text = controller.lastDirectionArrow,
                            color = Emerald400,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = current.actionHint,
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
