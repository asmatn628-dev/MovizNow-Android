package com.moviznow.app.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.moviznow.app.ui.theme.Emerald400
import kotlinx.coroutines.launch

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
    /**
     * True on Android TV at launch, or on ANY device (including mobile phones/tablets)
     * the instant a remote / D-pad / keyboard navigation key is pressed.
     * Automatically resets to false on touch interaction so mobile touch stays clean.
     */
    var isRemoteMode by mutableStateOf(isTvDevice)
        private set

    fun onRemoteKeyEvent(keyCode: Int): Boolean {
        val isNavigationKey = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_UP_LEFT,
            KeyEvent.KEYCODE_DPAD_UP_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
            KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_NAVIGATE_NEXT,
            KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
            KeyEvent.KEYCODE_NAVIGATE_IN,
            KeyEvent.KEYCODE_NAVIGATE_OUT,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_SELECT -> true
            else -> false
        }
        if (isNavigationKey && !isRemoteMode) {
            isRemoteMode = true
        }
        return isNavigationKey
    }

    fun onTouchInteraction() {
        if (isRemoteMode) {
            isRemoteMode = false
        }
    }

    fun enableRemoteMode() {
        if (!isRemoteMode) {
            isRemoteMode = true
        }
    }
}

val LocalTvFocusController = staticCompositionLocalOf {
    TvFocusController(isTvDevice = false)
}

/**
 * Global IndicationNodeFactory provided via LocalIndication so EVERY clickable, selectable,
 * or toggleable component across the entire app automatically displays a crisp hover-style
 * highlight & border when focused via remote/D-pad (on TV or Mobile) or hovered by pointer,
 * and hides it immediately when switching back to touch.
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
    private var isHovered = false

    init {
        delegate(rippleFactory.create(interactionSource))
    }

    override fun onAttach() {
        coroutineScope.launch {
            var focusCount = 0
            var hoverCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focusCount++
                    is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                    is HoverInteraction.Enter -> hoverCount++
                    is HoverInteraction.Exit -> hoverCount = (hoverCount - 1).coerceAtLeast(0)
                }
                val nowFocused = focusCount > 0
                val nowHovered = hoverCount > 0
                if (nowFocused != isFocused || nowHovered != isHovered) {
                    isFocused = nowFocused
                    isHovered = nowHovered
                    invalidateDraw()
                }
            }
        }
        // Immediately redraw whenever remote mode toggles on/off (e.g. D-pad pressed or screen touched)
        coroutineScope.launch {
            snapshotFlow { controller.isRemoteMode }.collect {
                if (isFocused) {
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val showHighlight = isHovered || (isFocused && controller.isRemoteMode)
        if (showHighlight && size.width > 0f && size.height > 0f) {
            val minDim = minOf(size.width, size.height)
            val maxDim = maxOf(size.width, size.height)
            val isCompactCircle = maxDim <= 52.dp.toPx() && (maxDim - minDim) <= 6.dp.toPx()
            val cornerPx = if (isCompactCircle) {
                minDim / 2f
            } else {
                minOf(12.dp.toPx(), minDim / 2f)
            }
            val cornerRadius = CornerRadius(cornerPx, cornerPx)

            // Hover-like luminous tint over the clickable surface
            drawRoundRect(
                color = Emerald400.copy(alpha = 0.18f),
                cornerRadius = cornerRadius
            )

            // Crisp outer Emerald border
            val outerStrokePx = 2.5.dp.toPx()
            val outerInset = outerStrokePx / 2f
            drawRoundRect(
                color = Emerald400,
                topLeft = Offset(outerInset, outerInset),
                size = Size(
                    (size.width - outerStrokePx).coerceAtLeast(0f),
                    (size.height - outerStrokePx).coerceAtLeast(0f)
                ),
                cornerRadius = cornerRadius,
                style = Stroke(width = outerStrokePx)
            )

            // Subtle crisp inner white rim so highlight pops on both dark & bright posters
            val innerStrokePx = 1.dp.toPx()
            val innerInset = outerStrokePx + innerStrokePx / 2f
            if (size.width > innerInset * 2f && size.height > innerInset * 2f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.72f),
                    topLeft = Offset(innerInset, innerInset),
                    size = Size(
                        (size.width - innerInset * 2f).coerceAtLeast(0f),
                        (size.height - innerInset * 2f).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(
                        (cornerPx - outerStrokePx).coerceAtLeast(0f),
                        (cornerPx - outerStrokePx).coerceAtLeast(0f)
                    ),
                    style = Stroke(width = innerStrokePx)
                )
            }
        }
    }
}

/**
 * Enhances key buttons, tabs, chips, and cards with an exact-shape hover highlight drawn on top
 * of content (so poster images never cover the border) plus a smooth GPU hover scale lift when
 * focused in remote mode (TV or Mobile with remote) or hovered by pointer.
 * Hides immediately on touch interaction.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.tvFocusTarget(
    label: String = "",
    category: String = "BUTTON",
    actionHint: String = "OK",
    shape: Shape = RoundedCornerShape(12.dp),
    scaleOnFocus: Float = 1.04f,
    highlightColor: Color = Emerald400,
    showBorder: Boolean = true
): Modifier = composed {
    val controller = LocalTvFocusController.current
    var isFocused by remember { mutableStateOf(false) }
    val hoverInteractionSource = remember { MutableInteractionSource() }
    val isHovered by hoverInteractionSource.collectIsHoveredAsState()

    val showHighlight = isHovered || (isFocused && controller.isRemoteMode)
    val scale by animateFloatAsState(
        targetValue = if (showHighlight) scaleOnFocus else 1f,
        animationSpec = spring(stiffness = 520f),
        label = "TvHoverScale"
    )

    this
        .zIndex(if (showHighlight) 4f else 0f)
        .graphicsLayer {
            if (scale != 1f) {
                scaleX = scale
                scaleY = scale
            }
        }
        .hoverable(interactionSource = hoverInteractionSource)
        .onFocusChanged { state ->
            isFocused = state.isFocused
        }
        .drawWithContent {
            drawContent()
            if (showHighlight && showBorder && size.width > 0f && size.height > 0f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = highlightColor.copy(alpha = 0.14f)
                )
                drawOutline(
                    outline = outline,
                    color = highlightColor,
                    style = Stroke(width = 2.5.dp.toPx())
                )
                drawOutline(
                    outline = outline,
                    color = Color.White.copy(alpha = 0.8f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
}
