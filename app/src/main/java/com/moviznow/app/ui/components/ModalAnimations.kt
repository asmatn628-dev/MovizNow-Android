package com.moviznow.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Standard Jitter-Free Modal & Popup Animation Configuration (ported from modalAnimations.ts).
 * Uses RenderNode GPU-accelerated graphicsLayer transforms + damped spring physics
 * for 60fps/120fps opening and closing animations across all dialogs and popups.
 */
enum class ModalAnimationStyle {
    /** Standard centered cards/dialogs: scale 0.96->1 / 1->0.97, y +12dp->0 / 0->+8dp */
    CONTAINER,
    /** Full-screen or large browse modals (Collections, SharePreview, Media, Player): scale 0.98->1, y +8dp->0 */
    FULLSCREEN,
    /** Dropdowns & top-anchored popovers (NotificationMenu, GlobalSearchPopup): scale 0.96->1, y -6dp->0 */
    POPOVER,
    /** Bottom-anchored sheets: y +120dp->0 */
    BOTTOM_SHEET
}

private data class ModalMotionSpec(
    val enterScale: Float,
    val exitScale: Float,
    val enterOffsetY: Dp,
    val exitOffsetY: Dp,
    val dampingRatio: Float,
    val stiffness: Float
)

private fun ModalAnimationStyle.toSpec(): ModalMotionSpec = when (this) {
    ModalAnimationStyle.CONTAINER -> ModalMotionSpec(
        enterScale = 0.96f,
        exitScale = 0.97f,
        enterOffsetY = 12.dp,
        exitOffsetY = 8.dp,
        dampingRatio = 0.84f,   // damping 28, stiffness 350, mass 0.8
        stiffness = 437.5f
    )
    ModalAnimationStyle.FULLSCREEN -> ModalMotionSpec(
        enterScale = 0.98f,
        exitScale = 0.98f,
        enterOffsetY = 8.dp,
        exitOffsetY = 8.dp,
        dampingRatio = 0.88f,   // damping 30, stiffness 360, mass 0.8
        stiffness = 450f
    )
    ModalAnimationStyle.POPOVER -> ModalMotionSpec(
        enterScale = 0.96f,
        exitScale = 0.96f,
        enterOffsetY = (-6).dp,
        exitOffsetY = (-6).dp,
        dampingRatio = 0.80f,   // damping 26, stiffness 380, mass 0.7
        stiffness = 543f
    )
    ModalAnimationStyle.BOTTOM_SHEET -> ModalMotionSpec(
        enterScale = 1f,
        exitScale = 1f,
        enterOffsetY = 120.dp,
        exitOffsetY = 120.dp,
        dampingRatio = 0.94f,   // damping 30, stiffness 320, mass 0.8
        stiffness = 400f
    )
}

private val ModalEaseOut = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

/**
 * Animated full-window Dialog wrapper providing GPU-accelerated spring entrance & exit animations
 * plus 200ms ease-out backdrop fade. Supports both:
 *  - `visible` state toggling (`AnimatedModalDialog(visible = isOpen, ...)`)
 *  - `if (show) { AnimatedModalDialog { dismiss -> ... } }` where internal `dismiss()` animates out first.
 */
@Composable
fun AnimatedModalDialog(
    visible: Boolean = true,
    onDismissRequest: () -> Unit,
    style: ModalAnimationStyle = ModalAnimationStyle.CONTAINER,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    backdropColor: Color = Color.Black.copy(alpha = 0.72f),
    dismissOnBackdropClick: Boolean = properties.dismissOnClickOutside,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.(animateAndDismiss: () -> Unit) -> Unit
) {
    val density = LocalDensity.current
    val spec = remember(style) { style.toSpec() }
    val enterOffsetPx = remember(spec, density) { with(density) { spec.enterOffsetY.toPx() } }
    val exitOffsetPx = remember(spec, density) { with(density) { spec.exitOffsetY.toPx() } }

    var isMounted by remember { mutableStateOf(visible) }
    var targetVisible by remember { mutableStateOf(visible) }
    var isClosing by remember { mutableStateOf(false) }

    val backdropAlpha = remember { Animatable(0f) }
    val containerAlpha = remember { Animatable(0f) }
    val containerScale = remember { Animatable(spec.enterScale) }
    val containerOffsetY = remember { Animatable(enterOffsetPx) }

    val springSpec: SpringSpec<Float> = remember(spec) {
        spring(dampingRatio = spec.dampingRatio, stiffness = spec.stiffness)
    }

    val currentOnDismiss by rememberUpdatedState(onDismissRequest)

    val triggerDismiss: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            targetVisible = false
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            if (!isMounted) {
                backdropAlpha.snapTo(0f)
                containerAlpha.snapTo(0f)
                containerScale.snapTo(spec.enterScale)
                containerOffsetY.snapTo(enterOffsetPx)
            }
            isClosing = false
            isMounted = true
            targetVisible = true
        } else if (isMounted) {
            targetVisible = false
        }
    }

    LaunchedEffect(isMounted, targetVisible) {
        if (!isMounted) return@LaunchedEffect

        if (targetVisible) {
            coroutineScope {
                launch {
                    backdropAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 200, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 160, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerScale.animateTo(targetValue = 1f, animationSpec = springSpec)
                }
                launch {
                    containerOffsetY.animateTo(targetValue = 0f, animationSpec = springSpec)
                }
            }
        } else {
            val wasTriggeredInternally = isClosing
            coroutineScope {
                launch {
                    backdropAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 180, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 160, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerScale.animateTo(
                        targetValue = spec.exitScale,
                        animationSpec = tween(durationMillis = 170, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerOffsetY.animateTo(
                        targetValue = exitOffsetPx,
                        animationSpec = tween(durationMillis = 170, easing = ModalEaseOut)
                    )
                }
            }
            isMounted = false
            isClosing = false
            if (wasTriggeredInternally) {
                currentOnDismiss()
            }
        }
    }

    if (!isMounted) return

    val dialogProps = remember(properties) {
        DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = false, // Handled smoothly via animated backdrop click
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = properties.decorFitsSystemWindows
        )
    }

    Dialog(
        onDismissRequest = {
            if (properties.dismissOnBackPress) {
                triggerDismiss()
            }
        },
        properties = dialogProps
    ) {
        // Clear Android's un-animated default window dim so our Compose backdrop animates cleanly
        val view = LocalView.current
        SideEffect {
            runCatching {
                (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
            }
        }

        BackHandler(enabled = properties.dismissOnBackPress) {
            triggerDismiss()
        }

        val tvFocusController = LocalTvFocusController.current

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                        tvFocusController.onRemoteKeyEvent(native.keyCode)
                        if (properties.dismissOnBackPress && isKeyboardBackKeyEvent(native) && native.repeatCount == 0) {
                            triggerDismiss()
                            return@onPreviewKeyEvent true
                        }
                    } else if (native.action == android.view.KeyEvent.ACTION_UP &&
                        properties.dismissOnBackPress &&
                        isKeyboardBackKeyEvent(native)
                    ) {
                        return@onPreviewKeyEvent true
                    }
                    false
                }
                .graphicsLayer { alpha = backdropAlpha.value }
                .background(backdropColor)
                .then(
                    if (dismissOnBackdropClick) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures { triggerDismiss() }
                        }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = contentAlignment
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = containerAlpha.value
                        scaleX = containerScale.value
                        scaleY = containerScale.value
                        translationY = containerOffsetY.value
                        compositingStrategy = CompositingStrategy.Auto
                    },
                contentAlignment = contentAlignment
            ) {
                content(triggerDismiss)
            }
        }
    }
}

/**
 * Animated in-layout overlay (non-Dialog) for popups embedded directly in a parent Box,
 * such as GlobalSearchPopup. Keeps content mounted until closing animation finishes.
 */
@Composable
fun AnimatedModalOverlay(
    visible: Boolean,
    onBackdropClick: () -> Unit,
    style: ModalAnimationStyle = ModalAnimationStyle.POPOVER,
    backdropColor: Color = Color.Black.copy(alpha = 0.62f),
    dismissOnBackdropClick: Boolean = true,
    backHandlerEnabled: Boolean = true,
    contentAlignment: Alignment = Alignment.TopCenter,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(animateAndDismiss: () -> Unit) -> Unit
) {
    val density = LocalDensity.current
    val spec = remember(style) { style.toSpec() }
    val enterOffsetPx = remember(spec, density) { with(density) { spec.enterOffsetY.toPx() } }
    val exitOffsetPx = remember(spec, density) { with(density) { spec.exitOffsetY.toPx() } }

    var isMounted by remember { mutableStateOf(visible) }
    var targetVisible by remember { mutableStateOf(visible) }
    var isClosing by remember { mutableStateOf(false) }

    val backdropAlpha = remember { Animatable(0f) }
    val containerAlpha = remember { Animatable(0f) }
    val containerScale = remember { Animatable(spec.enterScale) }
    val containerOffsetY = remember { Animatable(enterOffsetPx) }

    val springSpec: SpringSpec<Float> = remember(spec) {
        spring(dampingRatio = spec.dampingRatio, stiffness = spec.stiffness)
    }

    val currentOnBackdropClick by rememberUpdatedState(onBackdropClick)

    val triggerDismiss: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            targetVisible = false
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            if (!isMounted) {
                backdropAlpha.snapTo(0f)
                containerAlpha.snapTo(0f)
                containerScale.snapTo(spec.enterScale)
                containerOffsetY.snapTo(enterOffsetPx)
            }
            isClosing = false
            isMounted = true
            targetVisible = true
        } else if (isMounted) {
            targetVisible = false
        }
    }

    LaunchedEffect(isMounted, targetVisible) {
        if (!isMounted) return@LaunchedEffect

        if (targetVisible) {
            coroutineScope {
                launch {
                    backdropAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 200, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerAlpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 160, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerScale.animateTo(targetValue = 1f, animationSpec = springSpec)
                }
                launch {
                    containerOffsetY.animateTo(targetValue = 0f, animationSpec = springSpec)
                }
            }
        } else {
            val wasTriggeredInternally = isClosing
            coroutineScope {
                launch {
                    backdropAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 180, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 160, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerScale.animateTo(
                        targetValue = spec.exitScale,
                        animationSpec = tween(durationMillis = 170, easing = ModalEaseOut)
                    )
                }
                launch {
                    containerOffsetY.animateTo(
                        targetValue = exitOffsetPx,
                        animationSpec = tween(durationMillis = 170, easing = ModalEaseOut)
                    )
                }
            }
            isMounted = false
            isClosing = false
            if (wasTriggeredInternally) {
                currentOnBackdropClick()
            }
        }
    }

    if (!isMounted) return

    BackHandler(enabled = backHandlerEnabled) {
        triggerDismiss()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = backdropAlpha.value }
            .background(backdropColor)
            .pointerInput(dismissOnBackdropClick) {
                detectTapGestures {
                    if (dismissOnBackdropClick) {
                        triggerDismiss()
                    }
                }
            },
        contentAlignment = contentAlignment
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    alpha = containerAlpha.value
                    scaleX = containerScale.value
                    scaleY = containerScale.value
                    translationY = containerOffsetY.value
                    compositingStrategy = CompositingStrategy.Auto
                },
            contentAlignment = contentAlignment
        ) {
            content(triggerDismiss)
        }
    }
}
