package com.moviznow.app.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.hypot
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.moviznow.app.ui.theme.Emerald400
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val pm = context.packageManager
    val hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    @Suppress("DEPRECATION")
    val hasTelevision = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
    return isTvMode || hasLeanback || hasTelevision
}

/**
 * Detects hardware keyboard / gamepad / remote Back shortcuts that Android does not
 * always route to OnBackPressedDispatcher (e.g., Escape, Gamepad B, Alt+Left).
 */
fun isKeyboardBackKeyEvent(event: KeyEvent): Boolean {
    return when (event.keyCode) {
        KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_NAVIGATE_OUT -> true
        KeyEvent.KEYCODE_DPAD_LEFT -> event.isAltPressed
        else -> false
    }
}

enum class TvHighlightMode {
    NONE,
    FOCUS,
    HOVER
}

@Stable
class TvFocusController(
    val isTvDevice: Boolean
) {
    private val idGenerator = AtomicLong(1L)
    private var suppressHoverUntilPointerMove = isTvDevice
    private var lastRemoteKeyUptimeMs = 0L
    private var lastHoverX = Float.NaN
    private var lastHoverY = Float.NaN

    /**
     * True on Android TV at launch, or on ANY device (including mobile phones/tablets)
     * the instant a remote / D-pad / keyboard navigation key is pressed.
     * Automatically resets to false on touch interaction so mobile touch stays clean.
     */
    var isRemoteMode by mutableStateOf(isTvDevice)
        private set

    /**
     * Deterministic single-owner highlight state separating remote/keyboard focus from
     * pointer hover. Eliminates both timing races between tvFocusTarget & TvFocusIndication
     * and dual-card hover artifacts.
     */
    var highlightMode by mutableStateOf(TvHighlightMode.NONE)
        private set

    var activeFocusTargetId by mutableLongStateOf(0L)
        private set

    var activeFocusTargetDrawsBorder by mutableStateOf(false)
        private set

    var activeFocusIndicationId by mutableLongStateOf(0L)
        private set

    var activeHoverId by mutableLongStateOf(0L)
        private set

    var activeHoverIsTarget by mutableStateOf(false)
        private set

    /**
     * Optional window-level hardware key interceptor used by fullscreen video players
     * so universal keyboard shortcuts (K/Space, J/L, M, C, F, 0-9, etc.) work reliably
     * even when overlay controls are hidden and no Compose node holds focus.
     */
    var activeKeyInterceptor: ((KeyEvent) -> Boolean)? = null

    fun nextHighlightId(): Long = idGenerator.getAndIncrement()

    fun claimFocusTarget(id: Long, drawsBorder: Boolean) {
        activeFocusTargetId = id
        activeFocusTargetDrawsBorder = drawsBorder
        activeHoverId = 0L
        activeHoverIsTarget = false
        highlightMode = TvHighlightMode.FOCUS
    }

    fun releaseFocusTarget(id: Long) {
        if (activeFocusTargetId == id) {
            activeFocusTargetId = 0L
            activeFocusTargetDrawsBorder = false
            if (highlightMode == TvHighlightMode.FOCUS && activeFocusIndicationId == 0L) {
                highlightMode = TvHighlightMode.NONE
            }
        }
    }

    fun claimFocusIndication(id: Long) {
        activeFocusIndicationId = id
        activeHoverId = 0L
        activeHoverIsTarget = false
        highlightMode = TvHighlightMode.FOCUS
    }

    fun releaseFocusIndication(id: Long) {
        if (activeFocusIndicationId == id) {
            activeFocusIndicationId = 0L
            if (highlightMode == TvHighlightMode.FOCUS && activeFocusTargetId == 0L) {
                highlightMode = TvHighlightMode.NONE
            }
        }
    }

    fun claimHover(id: Long, isTarget: Boolean) {
        // Never allow synthetic or stationary HoverInteraction.Enter (e.g., triggered by
        // LazyColumn BringIntoView scroll, focus scale animation, or parked cursor on TV)
        // to hijack visual highlight away from active D-pad focus.
        val msSinceRemoteKey = SystemClock.uptimeMillis() - lastRemoteKeyUptimeMs
        if (suppressHoverUntilPointerMove ||
            msSinceRemoteKey < 1200L ||
            (isRemoteMode && highlightMode == TvHighlightMode.FOCUS)
        ) {
            return
        }
        activeHoverId = id
        activeHoverIsTarget = isTarget
        highlightMode = TvHighlightMode.HOVER
    }

    fun releaseHover(id: Long) {
        if (activeHoverId == id) {
            activeHoverId = 0L
            activeHoverIsTarget = false
            if (highlightMode == TvHighlightMode.HOVER) {
                highlightMode = if (isRemoteMode && (activeFocusTargetId != 0L || activeFocusIndicationId != 0L)) {
                    TvHighlightMode.FOCUS
                } else {
                    TvHighlightMode.NONE
                }
            }
        }
    }

    fun clearActiveHighlight() {
        activeFocusTargetId = 0L
        activeFocusTargetDrawsBorder = false
        activeFocusIndicationId = 0L
        activeHoverId = 0L
        activeHoverIsTarget = false
        highlightMode = TvHighlightMode.NONE
    }

    fun onPointerMotionEvent(ev: MotionEvent) {
        val isPointerSource = (ev.source and InputDevice.SOURCE_CLASS_POINTER) != 0
        if (!isPointerSource) return
        when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                // Record cursor position without unsuppressing hover so spurious enter events don't steal focus
                lastHoverX = ev.x
                lastHoverY = ev.y
            }
            MotionEvent.ACTION_HOVER_MOVE -> {
                if (lastHoverX.isNaN() || lastHoverY.isNaN()) {
                    lastHoverX = ev.x
                    lastHoverY = ev.y
                    return
                }
                val distance = hypot((ev.x - lastHoverX).toDouble(), (ev.y - lastHoverY).toDouble())
                if (distance >= 6.0) {
                    lastHoverX = ev.x
                    lastHoverY = ev.y
                    if (SystemClock.uptimeMillis() - lastRemoteKeyUptimeMs > 250L) {
                        suppressHoverUntilPointerMove = false
                        if (highlightMode == TvHighlightMode.FOCUS) {
                            highlightMode = TvHighlightMode.NONE
                        }
                    }
                }
            }
        }
    }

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
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_NAVIGATE_NEXT,
            KeyEvent.KEYCODE_NAVIGATE_PREVIOUS,
            KeyEvent.KEYCODE_NAVIGATE_IN,
            KeyEvent.KEYCODE_NAVIGATE_OUT,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> true
            else -> false
        }
        if (isNavigationKey) {
            enableRemoteMode()
        }
        return isNavigationKey
    }

    fun onTouchInteraction() {
        suppressHoverUntilPointerMove = false
        if (isRemoteMode || highlightMode != TvHighlightMode.NONE || activeFocusTargetId != 0L || activeFocusIndicationId != 0L || activeHoverId != 0L) {
            isRemoteMode = false
            clearActiveHighlight()
        }
    }

    fun enableRemoteMode() {
        lastRemoteKeyUptimeMs = SystemClock.uptimeMillis()
        suppressHoverUntilPointerMove = true
        activeHoverId = 0L
        activeHoverIsTarget = false
        if (!isRemoteMode) {
            isRemoteMode = true
        }
        if (highlightMode == TvHighlightMode.HOVER) {
            highlightMode = if (activeFocusTargetId != 0L || activeFocusIndicationId != 0L) {
                TvHighlightMode.FOCUS
            } else {
                TvHighlightMode.NONE
            }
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

    private val nodeId = controller.nextHighlightId()
    private var isFocused = false
    private var isHovered = false

    init {
        delegate(rippleFactory.create(interactionSource))
    }

    override fun onAttach() {
        isFocused = false
        isHovered = false

        coroutineScope.launch {
            var focusCount = 0
            var hoverCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> {
                        focusCount++
                        if (controller.isRemoteMode) {
                            controller.claimFocusIndication(nodeId)
                        }
                    }
                    is FocusInteraction.Unfocus -> {
                        focusCount = (focusCount - 1).coerceAtLeast(0)
                        if (focusCount == 0) {
                            controller.releaseFocusIndication(nodeId)
                        }
                    }
                    is HoverInteraction.Enter -> {
                        hoverCount++
                        if (!controller.activeHoverIsTarget || controller.activeHoverId == 0L) {
                            controller.claimHover(nodeId, isTarget = false)
                        }
                    }
                    is HoverInteraction.Exit -> {
                        hoverCount = (hoverCount - 1).coerceAtLeast(0)
                        if (hoverCount == 0) {
                            controller.releaseHover(nodeId)
                        }
                    }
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

        // Immediately redraw ONLY when highlight visibility changes (avoids attach-time invalidateDraw storms during scroll)
        coroutineScope.launch {
            var prevRemoteMode = controller.isRemoteMode
            var prevOwnsHighlight = false
            snapshotFlow {
                val remote = controller.isRemoteMode
                val mode = controller.highlightMode
                val focusTargetOwnsBorder =
                    controller.activeFocusTargetId != 0L && controller.activeFocusTargetDrawsBorder
                val ownsFocus = mode == TvHighlightMode.FOCUS &&
                    remote &&
                    controller.activeFocusIndicationId == nodeId &&
                    !focusTargetOwnsBorder
                val ownsHover = mode == TvHighlightMode.HOVER &&
                    !controller.activeHoverIsTarget &&
                    controller.activeHoverId == nodeId
                val ownsHighlight = ownsFocus || ownsHover
                (if (remote) 1 else 0) or (if (ownsHighlight) 2 else 0)
            }.collect { flags ->
                val remoteMode = (flags and 1) != 0
                val ownsHighlight = (flags and 2) != 0
                if (remoteMode && !prevRemoteMode && isFocused) {
                    controller.claimFocusIndication(nodeId)
                }
                prevRemoteMode = remoteMode
                if (ownsHighlight != prevOwnsHighlight) {
                    prevOwnsHighlight = ownsHighlight
                    invalidateDraw()
                }
            }
        }
    }

    override fun onReset() {
        super.onReset()
        isFocused = false
        isHovered = false
        controller.releaseFocusIndication(nodeId)
        controller.releaseHover(nodeId)
    }

    override fun onDetach() {
        super.onDetach()
        isFocused = false
        isHovered = false
        controller.releaseFocusIndication(nodeId)
        controller.releaseHover(nodeId)
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val focusTargetOwnsBorder =
            controller.activeFocusTargetId != 0L && controller.activeFocusTargetDrawsBorder
        val showFocus = controller.highlightMode == TvHighlightMode.FOCUS &&
            controller.isRemoteMode &&
            isFocused &&
            controller.activeFocusIndicationId == nodeId &&
            !focusTargetOwnsBorder
        val showHover = controller.highlightMode == TvHighlightMode.HOVER &&
            isHovered &&
            !controller.activeHoverIsTarget &&
            controller.activeHoverId == nodeId
        val showHighlight = showFocus || showHover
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
 * Enforces strict single-owner exclusivity so two content cards can NEVER highlight at once.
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
    if (!controller.isTvDevice && !controller.isRemoteMode) {
        return@composed this
    }
    val targetId = remember(controller) { controller.nextHighlightId() }
    var isFocused by remember { mutableStateOf(false) }
    var isHovered by remember { mutableStateOf(false) }
    val hoverInteractionSource = remember { MutableInteractionSource() }

    // Track fresh pointer Enter/Exit interactions so a stationary pointer never steals
    // highlight back from keyboard/remote focus on another card.
    LaunchedEffect(hoverInteractionSource, controller, targetId) {
        var hoverCount = 0
        hoverInteractionSource.interactions.collect { interaction ->
            when (interaction) {
                is HoverInteraction.Enter -> {
                    hoverCount++
                    isHovered = true
                    controller.claimHover(targetId, isTarget = true)
                }
                is HoverInteraction.Exit -> {
                    hoverCount = (hoverCount - 1).coerceAtLeast(0)
                    isHovered = hoverCount > 0
                    if (!isHovered) {
                        controller.releaseHover(targetId)
                    }
                }
            }
        }
    }

    // If user focuses an element and then switches into remote mode, claim highlight immediately.
    LaunchedEffect(controller.isRemoteMode) {
        if (controller.isRemoteMode && isFocused) {
            controller.claimFocusTarget(targetId, showBorder)
        }
    }

    DisposableEffect(controller, targetId) {
        onDispose {
            controller.releaseFocusTarget(targetId)
            controller.releaseHover(targetId)
        }
    }

    val showHighlight by remember(controller, targetId) {
        derivedStateOf {
            val showFocusHighlight = controller.highlightMode == TvHighlightMode.FOCUS &&
                controller.isRemoteMode &&
                isFocused &&
                controller.activeFocusTargetId == targetId
            val showHoverHighlight = controller.highlightMode == TvHighlightMode.HOVER &&
                isHovered &&
                controller.activeHoverIsTarget &&
                controller.activeHoverId == targetId
            showFocusHighlight || showHoverHighlight
        }
    }
    val scaleState = animateFloatAsState(
        targetValue = if (showHighlight) scaleOnFocus else 1f,
        animationSpec = spring(stiffness = 520f),
        label = "TvHoverScale"
    )

    this
        .zIndex(if (showHighlight) 4f else 0f)
        .graphicsLayer {
            val s = scaleState.value
            if (s != 1f) {
                scaleX = s
                scaleY = s
            }
        }
        .hoverable(interactionSource = hoverInteractionSource)
        .onFocusChanged { state ->
            val nowFocused = state.isFocused
            isFocused = nowFocused
            if (nowFocused && controller.isRemoteMode) {
                controller.claimFocusTarget(targetId, showBorder)
            } else if (!nowFocused) {
                controller.releaseFocusTarget(targetId)
            }
        }
        .drawWithContent {
            drawContent()
            if (showHighlight && showBorder && size.width > 0f && size.height > 0f) {
                // Soft luminous tint across the focused surface
                val fillOutline = shape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = fillOutline,
                    color = highlightColor.copy(alpha = 0.16f)
                )

                // Crisp outer Emerald stroke inset cleanly inside bounds so parent clips never slice it
                val outerStrokePx = 3.dp.toPx()
                val outerInset = outerStrokePx / 2f
                if (size.width > outerStrokePx && size.height > outerStrokePx) {
                    inset(horizontal = outerInset, vertical = outerInset) {
                        val outerOutline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(
                            outline = outerOutline,
                            color = highlightColor,
                            style = Stroke(width = outerStrokePx)
                        )
                    }
                }

                // Crisp inner white rim so highlight pops on both dark & bright posters
                val innerStrokePx = 1.dp.toPx()
                val innerInset = outerStrokePx + innerStrokePx / 2f
                if (size.width > innerInset * 2f && size.height > innerInset * 2f) {
                    inset(horizontal = innerInset, vertical = innerInset) {
                        val innerOutline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(
                            outline = innerOutline,
                            color = Color.White.copy(alpha = 0.85f),
                            style = Stroke(width = innerStrokePx)
                        )
                    }
                }
            }
        }
}

/**
 * Enables brief, smooth step-by-step D-pad / keyboard scrolling on LazyColumn screens.
 *
 * - When [isReadingPage] is `true` (for text-heavy / non-clickable screens like About, Terms,
 *   Privacy Policy, Contact), the list itself accepts focus so pressing Up/Down smoothly scrolls
 *   by [stepDp] per press instead of jumping straight to the start or end. At the top/bottom
 *   boundaries, focus naturally hands off to header Back or footer action buttons.
 * - When [isReadingPage] is `false` (mixed interactive pages like MovieDetails, Reviews,
 *   Membership, FreeMovies, Settings), unhandled Up/Down and PageUp/PageDown keys smoothly step
 *   through non-clickable sections instead of stalling or jumping.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.remoteStepScroll(
    listState: LazyListState,
    stepDp: Dp = 180.dp,
    isReadingPage: Boolean = false,
    focusRequester: FocusRequester? = null
): Modifier = composed {
    val controller = LocalTvFocusController.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val stepPx = remember(density, stepDp) { with(density) { stepDp.toPx() } }
    val pageStepPx = remember(density) { with(density) { 420.dp.toPx() } }
    var isSelfFocused by remember { mutableStateOf(false) }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun smoothStep(deltaPx: Float, followDirection: FocusDirection? = null) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            listState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 170)
            )
            if (followDirection != null) {
                withFrameNanos { }
                try {
                    focusManager.moveFocus(followDirection)
                } catch (_: Exception) {}
            }
        }
    }

    var mod = this
    if (focusRequester != null) {
        mod = mod.focusRequester(focusRequester)
    }

    if (!isReadingPage) {
        mod = mod
            .focusProperties {
                exit = { direction ->
                    when (direction) {
                        FocusDirection.Down -> if (listState.canScrollForward) FocusRequester.Cancel else FocusRequester.Default
                        FocusDirection.Up -> if (listState.canScrollBackward) FocusRequester.Cancel else FocusRequester.Default
                        else -> FocusRequester.Default
                    }
                }
            }
            .focusGroup()
    }

    mod = mod.onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                controller.enableRemoteMode()
                if (listState.canScrollForward) {
                    smoothStep(pageStepPx, FocusDirection.Down)
                    true
                } else false
            }
            KeyEvent.KEYCODE_PAGE_UP -> {
                controller.enableRemoteMode()
                if (listState.canScrollBackward) {
                    smoothStep(-pageStepPx, FocusDirection.Up)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isReadingPage && isSelfFocused) {
                    controller.enableRemoteMode()
                    if (listState.canScrollForward) {
                        smoothStep(stepPx)
                        true
                    } else {
                        // Reached the bottom — allow focus to enter bottom action buttons
                        focusManager.moveFocus(FocusDirection.Enter)
                    }
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isReadingPage && isSelfFocused) {
                    controller.enableRemoteMode()
                    if (listState.canScrollBackward) {
                        smoothStep(-stepPx)
                        true
                    } else {
                        // Reached the top — let focus move up to TopBar Back button
                        false
                    }
                } else {
                    false
                }
            }
            else -> false
        }
    }.onKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                controller.enableRemoteMode()
                if (focusManager.moveFocus(FocusDirection.Down)) {
                    true
                } else if (listState.canScrollForward) {
                    smoothStep(stepPx, FocusDirection.Down)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                controller.enableRemoteMode()
                if (focusManager.moveFocus(FocusDirection.Up)) {
                    true
                } else if (listState.canScrollBackward) {
                    smoothStep(-stepPx, FocusDirection.Up)
                    true
                } else false
            }
            else -> false
        }
    }

    if (isReadingPage) {
        mod = mod
            .onFocusChanged { state ->
                isSelfFocused = state.isFocused
            }
            .focusable()
    }

    mod
}

/**
 * Brief smooth step-scrolling overload for LazyVerticalGrid screens.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.remoteStepScroll(
    gridState: LazyGridState,
    stepDp: Dp = 200.dp
): Modifier = composed {
    val controller = LocalTvFocusController.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val stepPx = remember(density, stepDp) { with(density) { stepDp.toPx() } }
    val pageStepPx = remember(density) { with(density) { 420.dp.toPx() } }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun smoothStep(deltaPx: Float, followDirection: FocusDirection? = null) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            gridState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 170)
            )
            if (followDirection != null) {
                withFrameNanos { }
                try {
                    focusManager.moveFocus(followDirection)
                } catch (_: Exception) {}
            }
        }
    }

    this
        .focusProperties {
            exit = { direction ->
                when (direction) {
                    FocusDirection.Down -> if (gridState.canScrollForward) FocusRequester.Cancel else FocusRequester.Default
                    FocusDirection.Up -> if (gridState.canScrollBackward) FocusRequester.Cancel else FocusRequester.Default
                    else -> FocusRequester.Default
                }
            }
        }
        .focusGroup()
        .onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (gridState.canScrollForward) {
                        controller.enableRemoteMode()
                        smoothStep(pageStepPx, FocusDirection.Down)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_PAGE_UP -> {
                    if (gridState.canScrollBackward) {
                        controller.enableRemoteMode()
                        smoothStep(-pageStepPx, FocusDirection.Up)
                        true
                    } else false
                }
                else -> false
            }
        }
        .onKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            if (native.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    controller.enableRemoteMode()
                    if (focusManager.moveFocus(FocusDirection.Down)) {
                        true
                    } else if (gridState.canScrollForward) {
                        smoothStep(stepPx, FocusDirection.Down)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    controller.enableRemoteMode()
                    if (focusManager.moveFocus(FocusDirection.Up)) {
                        true
                    } else if (gridState.canScrollBackward) {
                        smoothStep(-stepPx, FocusDirection.Up)
                        true
                    } else false
                }
                else -> false
            }
        }
}

/**
 * Brief smooth step-scrolling overload for Column/Box verticalScroll(ScrollState) screens.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.remoteStepScroll(
    scrollState: ScrollState,
    stepDp: Dp = 180.dp,
    isReadingPage: Boolean = false,
    focusRequester: FocusRequester? = null
): Modifier = composed {
    val controller = LocalTvFocusController.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val stepPx = remember(density, stepDp) { with(density) { stepDp.toPx() } }
    val pageStepPx = remember(density) { with(density) { 420.dp.toPx() } }
    var isSelfFocused by remember { mutableStateOf(false) }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun smoothStep(deltaPx: Float, followDirection: FocusDirection? = null) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            scrollState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 170)
            )
            if (followDirection != null) {
                withFrameNanos { }
                try {
                    focusManager.moveFocus(followDirection)
                } catch (_: Exception) {}
            }
        }
    }

    var mod = this
    if (focusRequester != null) {
        mod = mod.focusRequester(focusRequester)
    }

    if (!isReadingPage) {
        mod = mod
            .focusProperties {
                exit = { direction ->
                    when (direction) {
                        FocusDirection.Down -> if (scrollState.canScrollForward) FocusRequester.Cancel else FocusRequester.Default
                        FocusDirection.Up -> if (scrollState.canScrollBackward) FocusRequester.Cancel else FocusRequester.Default
                        else -> FocusRequester.Default
                    }
                }
            }
            .focusGroup()
    }

    mod = mod.onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (scrollState.canScrollForward) {
                    controller.enableRemoteMode()
                    smoothStep(pageStepPx, FocusDirection.Down)
                    true
                } else false
            }
            KeyEvent.KEYCODE_PAGE_UP -> {
                if (scrollState.canScrollBackward) {
                    controller.enableRemoteMode()
                    smoothStep(-pageStepPx, FocusDirection.Up)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isReadingPage && isSelfFocused) {
                    controller.enableRemoteMode()
                    if (scrollState.canScrollForward) {
                        smoothStep(stepPx)
                        true
                    } else {
                        focusManager.moveFocus(FocusDirection.Enter)
                    }
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isReadingPage && isSelfFocused) {
                    controller.enableRemoteMode()
                    if (scrollState.canScrollBackward) {
                        smoothStep(-stepPx)
                        true
                    } else false
                } else false
            }
            else -> false
        }
    }.onKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                controller.enableRemoteMode()
                if (focusManager.moveFocus(FocusDirection.Down)) {
                    true
                } else if (scrollState.canScrollForward) {
                    smoothStep(stepPx, FocusDirection.Down)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                controller.enableRemoteMode()
                if (focusManager.moveFocus(FocusDirection.Up)) {
                    true
                } else if (scrollState.canScrollBackward) {
                    smoothStep(-stepPx, FocusDirection.Up)
                    true
                } else false
            }
            else -> false
        }
    }

    if (isReadingPage) {
        mod = mod
            .onFocusChanged { state ->
                isSelfFocused = state.isFocused
            }
            .focusable()
    }

    mod
}
