package com.moviznow.app.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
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
import kotlin.math.abs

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

@Stable
class TvFocusController(
    val isTvDevice: Boolean
) {
    private val idGenerator = AtomicLong(1L)

    /**
     * True on Android TV at launch, or on ANY device (including mobile phones/tablets)
     * the instant a remote / D-pad / keyboard navigation key is pressed.
     * Automatically resets to false on touch interaction so mobile touch stays clean.
     */
    var isRemoteMode by mutableStateOf(isTvDevice)
        private set

    /**
     * Single-owner highlight tokens guarantee at most ONE card/button can display
     * a hover/focus highlight at any moment across the entire window — eliminating
     * dual-card hover artifacts caused by stale pointer hover or recycled Lazy items.
     */
    var activeTargetId by mutableLongStateOf(0L)
        private set

    var activeTargetDrawsBorder by mutableStateOf(false)
        private set

    var activeIndicationId by mutableLongStateOf(0L)
        private set

    private var lastTargetClaimMs = 0L
    private var lastIndicationClaimMs = 0L

    /**
     * Optional window-level hardware key interceptor used by fullscreen video players
     * so universal keyboard shortcuts (K/Space, J/L, M, C, F, 0-9, etc.) work reliably
     * even when overlay controls are hidden and no Compose node holds focus.
     */
    var activeKeyInterceptor: ((KeyEvent) -> Boolean)? = null

    fun nextHighlightId(): Long = idGenerator.getAndIncrement()

    fun claimTarget(id: Long, drawsBorder: Boolean) {
        val now = SystemClock.uptimeMillis()
        activeTargetId = id
        activeTargetDrawsBorder = drawsBorder
        lastTargetClaimMs = now
        if (now - lastIndicationClaimMs > 40L) {
            activeIndicationId = 0L
        }
    }

    fun releaseTarget(id: Long) {
        if (activeTargetId == id) {
            activeTargetId = 0L
            activeTargetDrawsBorder = false
        }
    }

    fun claimIndication(id: Long) {
        val now = SystemClock.uptimeMillis()
        activeIndicationId = id
        lastIndicationClaimMs = now
        if (now - lastTargetClaimMs > 40L) {
            activeTargetId = 0L
            activeTargetDrawsBorder = false
        }
    }

    fun releaseIndication(id: Long) {
        if (activeIndicationId == id) {
            activeIndicationId = 0L
        }
    }

    /**
     * When a composable uses BOTH `tvFocusTarget(showBorder = true)` and `.clickable(...)`,
     * both claim focus within a few milliseconds. Suppress the generic indication box so
     * `tvFocusTarget` renders the single exact-shape highlight cleanly without double borders.
     */
    fun shouldSuppressIndication(): Boolean {
        return activeTargetId != 0L &&
            activeTargetDrawsBorder &&
            abs(lastTargetClaimMs - lastIndicationClaimMs) <= 40L
    }

    fun clearActiveHighlight() {
        activeTargetId = 0L
        activeTargetDrawsBorder = false
        activeIndicationId = 0L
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
        if (isNavigationKey && !isRemoteMode) {
            isRemoteMode = true
        }
        return isNavigationKey
    }

    fun onTouchInteraction() {
        if (isRemoteMode || activeTargetId != 0L || activeIndicationId != 0L) {
            isRemoteMode = false
            clearActiveHighlight()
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
                            controller.claimIndication(nodeId)
                        }
                    }
                    is FocusInteraction.Unfocus -> {
                        focusCount = (focusCount - 1).coerceAtLeast(0)
                    }
                    is HoverInteraction.Enter -> {
                        hoverCount++
                        controller.claimIndication(nodeId)
                    }
                    is HoverInteraction.Exit -> {
                        hoverCount = (hoverCount - 1).coerceAtLeast(0)
                    }
                }
                val nowFocused = focusCount > 0
                val nowHovered = hoverCount > 0
                if (!nowFocused && !nowHovered) {
                    controller.releaseIndication(nodeId)
                }
                if (nowFocused != isFocused || nowHovered != isHovered) {
                    isFocused = nowFocused
                    isHovered = nowHovered
                    invalidateDraw()
                }
            }
        }

        // Immediately redraw whenever remote mode or active highlight ownership changes
        coroutineScope.launch {
            var prevRemoteMode = controller.isRemoteMode
            snapshotFlow {
                Triple(controller.isRemoteMode, controller.activeIndicationId, controller.activeTargetId)
            }.collect { (remoteMode, _, _) ->
                if (remoteMode && !prevRemoteMode && isFocused) {
                    controller.claimIndication(nodeId)
                }
                prevRemoteMode = remoteMode
                if (isFocused || isHovered || controller.activeIndicationId == nodeId) {
                    invalidateDraw()
                }
            }
        }
    }

    override fun onReset() {
        super.onReset()
        isFocused = false
        isHovered = false
        controller.releaseIndication(nodeId)
    }

    override fun onDetach() {
        super.onDetach()
        isFocused = false
        isHovered = false
        controller.releaseIndication(nodeId)
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val isOwner = controller.activeIndicationId == nodeId && !controller.shouldSuppressIndication()
        val showHighlight = isOwner && (isHovered || (isFocused && controller.isRemoteMode))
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
    val targetId = remember(controller) { controller.nextHighlightId() }
    var isFocused by remember { mutableStateOf(false) }
    var isHovered by remember { mutableStateOf(false) }
    val hoverInteractionSource = remember { MutableInteractionSource() }

    // Track fresh pointer Enter/Exit interactions so a stationary pointer never steals
    // highlight back from keyboard/remote focus on another card.
    LaunchedEffect(hoverInteractionSource, controller, targetId, showBorder) {
        var hoverCount = 0
        hoverInteractionSource.interactions.collect { interaction ->
            when (interaction) {
                is HoverInteraction.Enter -> {
                    hoverCount++
                    isHovered = true
                    controller.claimTarget(targetId, showBorder)
                }
                is HoverInteraction.Exit -> {
                    hoverCount = (hoverCount - 1).coerceAtLeast(0)
                    isHovered = hoverCount > 0
                    if (!isHovered && !(isFocused && controller.isRemoteMode)) {
                        controller.releaseTarget(targetId)
                    }
                }
            }
        }
    }

    // If user focuses an element and then switches into remote mode, claim highlight immediately.
    LaunchedEffect(controller.isRemoteMode) {
        if (controller.isRemoteMode && isFocused) {
            controller.claimTarget(targetId, showBorder)
        }
    }

    DisposableEffect(controller, targetId) {
        onDispose {
            controller.releaseTarget(targetId)
        }
    }

    val isOwner = controller.activeTargetId == targetId
    val showHighlight = isOwner && (isHovered || (isFocused && controller.isRemoteMode))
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
            val nowFocused = state.isFocused
            isFocused = nowFocused
            if (nowFocused && controller.isRemoteMode) {
                controller.claimTarget(targetId, showBorder)
            } else if (!nowFocused && !isHovered) {
                controller.releaseTarget(targetId)
            }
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

    fun smoothStep(deltaPx: Float) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            listState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 190)
            )
        }
    }

    var mod = this
    if (focusRequester != null) {
        mod = mod.focusRequester(focusRequester)
    }

    mod = mod.onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                controller.enableRemoteMode()
                if (listState.canScrollForward) {
                    smoothStep(pageStepPx)
                    true
                } else false
            }
            KeyEvent.KEYCODE_PAGE_UP -> {
                controller.enableRemoteMode()
                if (listState.canScrollBackward) {
                    smoothStep(-pageStepPx)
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
                if (listState.canScrollForward) {
                    controller.enableRemoteMode()
                    smoothStep(stepPx)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (listState.canScrollBackward) {
                    controller.enableRemoteMode()
                    smoothStep(-stepPx)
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
fun Modifier.remoteStepScroll(
    gridState: LazyGridState,
    stepDp: Dp = 200.dp
): Modifier = composed {
    val controller = LocalTvFocusController.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val stepPx = remember(density, stepDp) { with(density) { stepDp.toPx() } }
    val pageStepPx = remember(density) { with(density) { 420.dp.toPx() } }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun smoothStep(deltaPx: Float) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            gridState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 190)
            )
        }
    }

    this
        .onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    if (gridState.canScrollForward) {
                        controller.enableRemoteMode()
                        smoothStep(pageStepPx)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_PAGE_UP -> {
                    if (gridState.canScrollBackward) {
                        controller.enableRemoteMode()
                        smoothStep(-pageStepPx)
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
                    if (gridState.canScrollForward) {
                        controller.enableRemoteMode()
                        smoothStep(stepPx)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (gridState.canScrollBackward) {
                        controller.enableRemoteMode()
                        smoothStep(-stepPx)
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

    fun smoothStep(deltaPx: Float) {
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            scrollState.animateScrollBy(
                value = deltaPx,
                animationSpec = tween(durationMillis = 190)
            )
        }
    }

    var mod = this
    if (focusRequester != null) {
        mod = mod.focusRequester(focusRequester)
    }

    mod = mod.onPreviewKeyEvent { keyEvent ->
        val native = keyEvent.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (scrollState.canScrollForward) {
                    controller.enableRemoteMode()
                    smoothStep(pageStepPx)
                    true
                } else false
            }
            KeyEvent.KEYCODE_PAGE_UP -> {
                if (scrollState.canScrollBackward) {
                    controller.enableRemoteMode()
                    smoothStep(-pageStepPx)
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
                if (scrollState.canScrollForward) {
                    controller.enableRemoteMode()
                    smoothStep(stepPx)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (scrollState.canScrollBackward) {
                    controller.enableRemoteMode()
                    smoothStep(-stepPx)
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
