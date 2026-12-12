package com.example.ui.screens

import com.example.data.GamepadOverlayOpacity
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.data.ConnectionRouteType
import com.example.data.GamepadLayout
import com.example.data.GamepadState
import com.example.data.StreamPhase
import com.example.data.TrackpadTransport
import com.example.data.VideoScaleMode
import com.example.ui.components.VideoStreamSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.GamepadFaceAmber
import com.example.ui.theme.GamepadFaceBlue
import com.example.ui.theme.GamepadFaceGreen
import com.example.ui.theme.GamepadFacePink
import com.example.ui.theme.GamepadFaceRed
import com.example.ui.theme.GamepadFaceTeal
import com.example.ui.theme.ObsidianBottom
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianTop
import com.example.ui.theme.PlayStationBlue
import com.example.ui.theme.PlayStationBlueBorder
import com.example.ui.theme.PlayStationBlueTint
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.XboxGreen
import com.example.ui.theme.XboxGreenBorder
import com.example.ui.theme.XboxGreenTint
import com.example.viewmodel.WindrigoUiState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private sealed class PointerControl {
    data class ButtonBit(val bit: Int) : PointerControl()
    data object DPad : PointerControl()
    data object FaceCluster : PointerControl()
    data object LeftTrigger : PointerControl()
    data object RightTrigger : PointerControl()
    data class FloatingStick(val isLeft: Boolean, val anchor: Offset) : PointerControl()
}

private data class GamepadGeometry(
    val width: Float,
    val height: Float,
    val l2Rect: Rect,
    val l1Rect: Rect,
    val r1Rect: Rect,
    val r2Rect: Rect,
    val selectRect: Rect,
    val guideCenter: Offset,
    val guideRadius: Float,
    val startRect: Rect,
    val dpadCenter: Offset,
    val dpadRadius: Float,
    val faceCenter: Offset,
    val faceSpread: Float,
    val faceBtnRadius: Float,
    val leftStickRest: Offset,
    val rightStickRest: Offset,
    val stickOuterRadius: Float,
    val stickThumbRadius: Float,
    val l3Center: Offset,
    val r3Center: Offset,
    val stickClickRadius: Float
) {
    fun faceButtonCenters(): List<Pair<Int, Offset>> = listOf(
        GamepadState.BTN_A to Offset(faceCenter.x, faceCenter.y + faceSpread),
        GamepadState.BTN_B to Offset(faceCenter.x + faceSpread, faceCenter.y),
        GamepadState.BTN_X to Offset(faceCenter.x - faceSpread, faceCenter.y),
        GamepadState.BTN_Y to Offset(faceCenter.x, faceCenter.y - faceSpread)
    )
}

private data class GamepadRenderState(
    val gamepadState: GamepadState = GamepadState(),
    val leftStickAnchor: Offset? = null,
    val leftStickKnob: Offset? = null,
    val rightStickAnchor: Offset? = null,
    val rightStickKnob: Offset? = null
)

@Composable
fun GamepadScreen(
    state: WindrigoUiState,
    onGamepadStateChanged: (GamepadState) -> Unit,
    onToggleLayout: (GamepadLayout) -> Unit,
    onToggleLiveStream: () -> Unit,
    onToggleScaleMode: () -> Unit,
    onCycleOverlayOpacity: () -> Unit,
    onStreamConnected: (width: Int, height: Int) -> Unit,
    onStreamError: (String) -> Unit,
    onRetryStream: () -> Unit,
    onExitGamepad: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val latestOnStateChanged by rememberUpdatedState(onGamepadStateChanged)
    val latestOnExit by rememberUpdatedState(onExitGamepad)

    val isXbox = state.gamepadLayout == GamepadLayout.XBOX
    val accent = if (isXbox) XboxGreen else PlayStationBlue
    val accentTint = if (isXbox) XboxGreenTint else PlayStationBlueTint
    val accentBorder = if (isXbox) XboxGreenBorder else PlayStationBlueBorder

    BackHandler(enabled = true) {
        latestOnExit()
    }

    // Lock sensor landscape + hide status & navigation bars cleanly during active gameplay
    DisposableEffect(context, view) {
        val activity = context.findActivity()
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val window = activity?.window
        val controller = if (window != null) {
            WindowCompat.getInsetsController(window, view)
        } else {
            null
        }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            latestOnStateChanged(GamepadState())
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
        }
    }

    var renderState by remember { mutableStateOf(GamepadRenderState()) }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val showLiveVideoLayer = state.isVideoStreamActive &&
        state.streamPhase == StreamPhase.STREAMING &&
        state.streamHost.isNotBlank() &&
        state.streamAuthToken.isNotBlank()

    val overlayAlpha = if (state.isVideoStreamActive) {
        state.gamepadOverlayOpacity.alpha
    } else {
        1.0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (showLiveVideoLayer) {
                    Modifier.background(Color.Black)
                } else {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentTint.copy(alpha = 0.22f),
                                ObsidianTop,
                                ObsidianBottom
                            )
                        )
                    )
                }
            )
            .testTag("gamepad_screen_root")
    ) {
        // Layer 1 (Bottom): Hardware MediaCodec H.264 SurfaceView when Stream & Play is ON
        if (showLiveVideoLayer) {
            VideoStreamSurface(
                host = state.streamHost,
                port = state.streamPort,
                authToken = state.streamAuthToken,
                initialWidth = state.streamWidth,
                initialHeight = state.streamHeight,
                scaleMode = state.videoScaleMode,
                onStreamConnected = onStreamConnected,
                onStreamError = onStreamError,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Layer 2 (Middle): Unified multi-touch translucent gamepad canvas
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = overlayAlpha }
                .pointerInput(Unit) {
                    val activeAssignments = mutableMapOf<PointerId, PointerControl>()
                    val activePositions = mutableMapOf<PointerId, Offset>()
                    var prevButtonsMask = 0
                    var prevL2Active = false
                    var prevR2Active = false

                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            if (w <= 0f || h <= 0f) continue
                            val geo = computeGeometry(w, h)

                            // Ignore touches inside the compact top-center HUD band so HUD buttons work cleanly
                            val hudSafeRect = Rect(
                                left = w * 0.18f,
                                top = 0f,
                                right = w * 0.82f,
                                bottom = h * 0.145f
                            )

                            for (change in event.changes) {
                                val id = change.id
                                if (change.pressed) {
                                    if (!activeAssignments.containsKey(id)) {
                                        if (hudSafeRect.contains(change.position)) {
                                            continue
                                        }
                                        val assigned = hitTestControl(change.position, geo, activeAssignments.values)
                                        if (assigned != null) {
                                            activeAssignments[id] = assigned
                                            activePositions[id] = change.position
                                            change.consume()
                                        }
                                    } else {
                                        activePositions[id] = change.position
                                        change.consume()
                                    }
                                } else {
                                    if (activeAssignments.containsKey(id)) {
                                        activeAssignments.remove(id)
                                        activePositions.remove(id)
                                        change.consume()
                                    }
                                }
                            }

                            // Recompute complete GamepadState from all currently held pointers
                            var buttons = 0
                            var lxShort: Short = 0
                            var lyShort: Short = 0
                            var rxShort: Short = 0
                            var ryShort: Short = 0
                            var l2 = 0
                            var r2 = 0
                            var leftAnchor: Offset? = null
                            var leftKnob: Offset? = null
                            var rightAnchor: Offset? = null
                            var rightKnob: Offset? = null

                            for ((pid, control) in activeAssignments) {
                                val pos = activePositions[pid] ?: continue
                                when (control) {
                                    is PointerControl.ButtonBit -> {
                                        buttons = buttons or control.bit
                                    }
                                    PointerControl.DPad -> {
                                        buttons = buttons or resolveDpadBits(pos, geo.dpadCenter, geo.dpadRadius)
                                    }
                                    PointerControl.FaceCluster -> {
                                        buttons = buttons or resolveFaceBit(pos, geo)
                                    }
                                    PointerControl.LeftTrigger -> {
                                        l2 = maxOf(l2, computeTriggerPressure(pos, geo.l2Rect))
                                    }
                                    PointerControl.RightTrigger -> {
                                        r2 = maxOf(r2, computeTriggerPressure(pos, geo.r2Rect))
                                    }
                                    is PointerControl.FloatingStick -> {
                                        val dx = pos.x - control.anchor.x
                                        val dy = pos.y - control.anchor.y
                                        val dist = hypot(dx, dy)
                                        val maxR = geo.stickOuterRadius
                                        val clampedDist = min(dist, maxR)
                                        val angle = atan2(dy, dx)
                                        val knob = if (dist > 0.5f) {
                                            Offset(
                                                control.anchor.x + cos(angle) * clampedDist,
                                                control.anchor.y + sin(angle) * clampedDist
                                            )
                                        } else {
                                            control.anchor
                                        }
                                        val normX = ((knob.x - control.anchor.x) / maxR).coerceIn(-1f, 1f)
                                        // Upward thumb drag = positive Y on Xbox/DS4 virtual stick
                                        val normY = (-(knob.y - control.anchor.y) / maxR).coerceIn(-1f, 1f)
                                        val sx = (normX * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                                        val sy = (normY * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                                        if (control.isLeft) {
                                            leftAnchor = control.anchor
                                            leftKnob = knob
                                            lxShort = sx
                                            lyShort = sy
                                        } else {
                                            rightAnchor = control.anchor
                                            rightKnob = knob
                                            rxShort = sx
                                            ryShort = sy
                                        }
                                    }
                                }
                            }

                            val newlyPressedButtons = buttons and prevButtonsMask.inv()
                            val l2NowActive = l2 > 20
                            val r2NowActive = r2 > 20
                            if (newlyPressedButtons != 0 ||
                                (l2NowActive && !prevL2Active) ||
                                (r2NowActive && !prevR2Active)
                            ) {
                                view.performHapticFeedback(
                                    HapticFeedbackConstants.KEYBOARD_TAP,
                                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                                )
                            }
                            prevButtonsMask = buttons
                            prevL2Active = l2NowActive
                            prevR2Active = r2NowActive

                            val nextGamepadState = GamepadState(
                                buttons = buttons,
                                lx = lxShort,
                                ly = lyShort,
                                rx = rxShort,
                                ry = ryShort,
                                l2 = l2,
                                r2 = r2
                            )
                            val nextRender = GamepadRenderState(
                                gamepadState = nextGamepadState,
                                leftStickAnchor = leftAnchor,
                                leftStickKnob = leftKnob,
                                rightStickAnchor = rightAnchor,
                                rightStickKnob = rightKnob
                            )
                            if (nextRender != renderState) {
                                renderState = nextRender
                                latestOnStateChanged(nextGamepadState)
                            }
                        }
                    }
                }
        ) {
            val geo = computeGeometry(size.width, size.height)
            val gp = renderState.gamepadState

            // Subtle console grid / ambient horizon glow
            drawLine(
                color = accent.copy(alpha = 0.12f),
                start = Offset(size.width * 0.10f, size.height * 0.25f),
                end = Offset(size.width * 0.90f, size.height * 0.25f),
                strokeWidth = 1.5f
            )

            // Shoulder Triggers & Bumpers
            drawAnalogTrigger(
                rect = geo.l2Rect,
                label = if (isXbox) "LT" else "L2",
                pressure = gp.l2,
                accent = accent,
                paint = labelPaint
            )
            drawShoulderBumper(
                rect = geo.l1Rect,
                label = if (isXbox) "LB" else "L1",
                pressed = (gp.buttons and GamepadState.BTN_L1) != 0,
                accent = accent,
                paint = labelPaint
            )
            drawShoulderBumper(
                rect = geo.r1Rect,
                label = if (isXbox) "RB" else "R1",
                pressed = (gp.buttons and GamepadState.BTN_R1) != 0,
                accent = accent,
                paint = labelPaint
            )
            drawAnalogTrigger(
                rect = geo.r2Rect,
                label = if (isXbox) "RT" else "R2",
                pressure = gp.r2,
                accent = accent,
                paint = labelPaint
            )

            // Center Select / Guide / Start cluster
            drawUtilityPill(
                rect = geo.selectRect,
                label = if (isXbox) "VIEW" else "SHARE",
                pressed = (gp.buttons and GamepadState.BTN_SELECT) != 0,
                accent = accent,
                paint = labelPaint
            )
            drawGuideButton(
                center = geo.guideCenter,
                radius = geo.guideRadius,
                label = if (isXbox) "X" else "PS",
                pressed = (gp.buttons and GamepadState.BTN_GUIDE) != 0,
                accent = accent,
                paint = labelPaint
            )
            drawUtilityPill(
                rect = geo.startRect,
                label = if (isXbox) "MENU" else "OPT",
                pressed = (gp.buttons and GamepadState.BTN_START) != 0,
                accent = accent,
                paint = labelPaint
            )

            // 8-Way D-Pad
            drawDPad(
                center = geo.dpadCenter,
                radius = geo.dpadRadius,
                mask = gp.buttons,
                accent = accent
            )

            // Floating Dynamic Left Analog Stick
            drawAnalogStick(
                anchor = renderState.leftStickAnchor ?: geo.leftStickRest,
                knob = renderState.leftStickKnob ?: (renderState.leftStickAnchor ?: geo.leftStickRest),
                outerRadius = geo.stickOuterRadius,
                thumbRadius = geo.stickThumbRadius,
                active = renderState.leftStickAnchor != null,
                label = "L",
                accent = accent,
                paint = labelPaint
            )

            // Floating Dynamic Right Analog Stick
            drawAnalogStick(
                anchor = renderState.rightStickAnchor ?: geo.rightStickRest,
                knob = renderState.rightStickKnob ?: (renderState.rightStickAnchor ?: geo.rightStickRest),
                outerRadius = geo.stickOuterRadius,
                thumbRadius = geo.stickThumbRadius,
                active = renderState.rightStickAnchor != null,
                label = "R",
                accent = accent,
                paint = labelPaint
            )

            // L3 & R3 Stick Click Buttons
            drawStickClickButton(
                center = geo.l3Center,
                radius = geo.stickClickRadius,
                label = "L3",
                pressed = (gp.buttons and GamepadState.BTN_L3) != 0,
                accent = accent,
                paint = labelPaint
            )
            drawStickClickButton(
                center = geo.r3Center,
                radius = geo.stickClickRadius,
                label = "R3",
                pressed = (gp.buttons and GamepadState.BTN_R3) != 0,
                accent = accent,
                paint = labelPaint
            )

            // Console-Accented Face Buttons Diamond (Xbox A/B/X/Y or PlayStation ✕/○/□/△)
            drawFaceButtons(
                geo = geo,
                mask = gp.buttons,
                isXbox = isXbox,
                paint = labelPaint
            )
        }

        // Layer 2.5: FFmpeg Auto-Download Progress / Stream Startup / Error Overlay
        AnimatedVisibility(
            visible = state.isVideoStreamActive && (
                state.streamPhase == StreamPhase.DOWNLOADING_FFMPEG ||
                    state.streamPhase == StreamPhase.STARTING ||
                    state.streamPhase == StreamPhase.ERROR
                ),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
        ) {
            StreamSetupOverlayCard(
                phase = state.streamPhase,
                progress = state.ffmpegDownloadProgress,
                message = state.streamStatusMessage,
                error = state.streamError,
                accent = ChampagneGold,
                onRetry = onRetryStream
            )
        }

        // Layer 3 (Top): Compact Translucent Top-Center HUD (Route, Live Stream Toggle, Fit/Fill, Opacity, Xbox/PS, Exit)
        GamepadTopHud(
            state = state,
            accent = accent,
            accentTint = accentTint,
            accentBorder = accentBorder,
            onToggleLiveStream = onToggleLiveStream,
            onToggleScaleMode = onToggleScaleMode,
            onCycleOverlayOpacity = onCycleOverlayOpacity,
            onToggleLayout = {
                onToggleLayout(if (isXbox) GamepadLayout.PLAYSTATION else GamepadLayout.XBOX)
            },
            onExitGamepad = onExitGamepad,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
        )
    }
}

@Composable
private fun StreamSetupOverlayCard(
    phase: StreamPhase,
    progress: Int,
    message: String,
    error: String?,
    accent: Color,
    onRetry: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .widthIn(min = 260.dp, max = 380.dp)
            .clip(shape)
            .background(ObsidianDeep.copy(alpha = 0.90f))
            .border(1.dp, accent.copy(alpha = 0.55f), shape)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag("stream_setup_overlay"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (phase) {
            StreamPhase.DOWNLOADING_FFMPEG -> {
                Text(
                    text = stringResource(R.string.gamepad_stream_downloading_title),
                    color = accent,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                LinearProgressIndicator(
                    progress = { (progress.coerceIn(0, 100) / 100f) },
                    color = accent,
                    trackColor = SubtleBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
                Text(
                    text = message.ifBlank { "Downloading static FFmpeg ($progress%)..." },
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            StreamPhase.STARTING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = message.ifBlank { stringResource(R.string.gamepad_stream_starting_title) },
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            StreamPhase.ERROR -> {
                Text(
                    text = error ?: "Video stream interrupted.",
                    color = Color(0xFFFF8E9B),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = Color(0xFF14110B)
                    ),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("gamepad_retry_stream_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.gamepad_stream_retry),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun GamepadTopHud(
    state: WindrigoUiState,
    accent: Color,
    accentTint: Color,
    accentBorder: Color,
    onToggleLiveStream: () -> Unit,
    onToggleScaleMode: () -> Unit,
    onCycleOverlayOpacity: () -> Unit,
    onToggleLayout: () -> Unit,
    onExitGamepad: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isWired = state.connectionRoute == ConnectionRouteType.WIRED_USB
    val isXbox = state.gamepadLayout == GamepadLayout.XBOX
    val pingText = when (val t = state.trackpadTransport) {
        is TrackpadTransport.UdpActive -> "${t.latencyMs}ms"
        TrackpadTransport.WebSocketFallback -> "WS"
        TrackpadTransport.Disconnected -> "..."
    }

    val hudShape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(hudShape)
            .background(ObsidianDeep.copy(alpha = 0.86f))
            .border(1.dp, accentBorder.copy(alpha = 0.65f), hudShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Wired USB / Wi-Fi Route Pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isWired) Icons.Rounded.Usb else Icons.Rounded.Wifi,
                contentDescription = null,
                tint = if (isWired) StatusLiveGreen else ChampagneGold,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (isWired) {
                    "${stringResource(R.string.gamepad_hud_wired)} • $pingText"
                } else {
                    "${stringResource(R.string.gamepad_hud_wifi)} • $pingText"
                },
                color = if (isWired) StatusLiveGreen else TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Live Stream ON / Gamepad Only Mode Toggle (keeps controller connected!)
        val streamToggleCd = stringResource(R.string.cd_gamepad_stream_toggle)
        val streamActive = state.isVideoStreamActive
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (streamActive) ChampagneGoldTint else Color(0xFF1A1F2B))
                .border(
                    1.dp,
                    if (streamActive) ChampagneGoldBorder else SubtleBorder,
                    RoundedCornerShape(999.dp)
                )
                .clickable(onClick = onToggleLiveStream)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { contentDescription = streamToggleCd }
                .testTag("gamepad_stream_mode_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (streamActive) Icons.Rounded.CastConnected else Icons.Rounded.VideocamOff,
                contentDescription = null,
                tint = if (streamActive) ChampagneGold else TextMuted,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (streamActive) {
                    stringResource(R.string.gamepad_hud_stream_on)
                } else {
                    stringResource(R.string.gamepad_hud_gamepad_only)
                },
                color = if (streamActive) ChampagneGold else TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Fit / Fill Scale Toggle & Overlay Opacity Toggle (shown when Streaming is active)
        if (streamActive) {
            val scaleCd = stringResource(R.string.cd_gamepad_scale_toggle)
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1A1F2B))
                    .border(1.dp, SubtleBorder, RoundedCornerShape(999.dp))
                    .clickable(onClick = onToggleScaleMode)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
                    .semantics { contentDescription = scaleCd }
                    .testTag("gamepad_scale_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AspectRatio,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = if (state.videoScaleMode == VideoScaleMode.FIT) {
                        stringResource(R.string.gamepad_hud_fit)
                    } else {
                        stringResource(R.string.gamepad_hud_fill)
                    },
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            val opacityCd = stringResource(R.string.cd_gamepad_opacity_toggle)
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1A1F2B))
                    .border(1.dp, SubtleBorder, RoundedCornerShape(999.dp))
                    .clickable(onClick = onCycleOverlayOpacity)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
                    .semantics { contentDescription = opacityCd }
                    .testTag("gamepad_opacity_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Opacity,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = state.gamepadOverlayOpacity.label,
                    color = accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Quick Console Label Switcher (Xbox / PS)
        val switchCd = stringResource(R.string.cd_gamepad_layout_switch)
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 46.dp, minHeight = 32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accentTint.copy(alpha = 0.8f))
                .border(1.dp, accentBorder, RoundedCornerShape(999.dp))
                .clickable(onClick = onToggleLayout)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { contentDescription = switchCd }
                .testTag("gamepad_layout_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SportsEsports,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (isXbox) "XBOX" else "PS",
                color = accent,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Exit Gamepad Button
        val exitCd = stringResource(R.string.cd_gamepad_exit)
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF2B1418))
                .border(1.dp, Color(0x88FF5C72), RoundedCornerShape(999.dp))
                .clickable(onClick = onExitGamepad)
                .padding(horizontal = 9.dp, vertical = 4.dp)
                .semantics { contentDescription = exitCd }
                .testTag("gamepad_exit_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = Color(0xFFFF7A8A),
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.gamepad_exit),
                color = Color(0xFFFFA0AC),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun computeGeometry(w: Float, h: Float): GamepadGeometry {
    val l2Rect = Rect(w * 0.025f, h * 0.035f, w * 0.165f, h * 0.225f)
    val l1Rect = Rect(w * 0.180f, h * 0.050f, w * 0.295f, h * 0.195f)
    val r1Rect = Rect(w * 0.705f, h * 0.050f, w * 0.820f, h * 0.195f)
    val r2Rect = Rect(w * 0.835f, h * 0.035f, w * 0.975f, h * 0.225f)

    val selectRect = Rect(w * 0.365f, h * 0.155f, w * 0.455f, h * 0.235f)
    val guideCenter = Offset(w * 0.50f, h * 0.195f)
    val guideRadius = min(w * 0.034f, h * 0.055f)
    val startRect = Rect(w * 0.545f, h * 0.155f, w * 0.635f, h * 0.235f)

    val dpadRadius = min(w * 0.095f, h * 0.185f)
    val dpadCenter = Offset(w * 0.125f, h * 0.455f)

    val faceSpread = min(w * 0.068f, h * 0.135f)
    val faceBtnRadius = faceSpread * 0.56f
    val faceCenter = Offset(w * 0.865f, h * 0.485f)

    val stickOuterRadius = min(w * 0.092f, h * 0.19f)
    val stickThumbRadius = stickOuterRadius * 0.44f
    val leftStickRest = Offset(w * 0.265f, h * 0.725f)
    val rightStickRest = Offset(w * 0.715f, h * 0.735f)

    val stickClickRadius = min(w * 0.032f, h * 0.062f)
    val l3Center = Offset(w * 0.415f, h * 0.865f)
    val r3Center = Offset(w * 0.585f, h * 0.865f)

    return GamepadGeometry(
        width = w,
        height = h,
        l2Rect = l2Rect,
        l1Rect = l1Rect,
        r1Rect = r1Rect,
        r2Rect = r2Rect,
        selectRect = selectRect,
        guideCenter = guideCenter,
        guideRadius = guideRadius,
        startRect = startRect,
        dpadCenter = dpadCenter,
        dpadRadius = dpadRadius,
        faceCenter = faceCenter,
        faceSpread = faceSpread,
        faceBtnRadius = faceBtnRadius,
        leftStickRest = leftStickRest,
        rightStickRest = rightStickRest,
        stickOuterRadius = stickOuterRadius,
        stickThumbRadius = stickThumbRadius,
        l3Center = l3Center,
        r3Center = r3Center,
        stickClickRadius = stickClickRadius
    )
}

private fun hitTestControl(
    pos: Offset,
    geo: GamepadGeometry,
    existing: Collection<PointerControl>
): PointerControl? {
    // 1. Shoulder triggers & bumpers (slightly inflated hit targets for ergonomics)
    if (geo.l2Rect.inflate(10f).contains(pos)) return PointerControl.LeftTrigger
    if (geo.r2Rect.inflate(10f).contains(pos)) return PointerControl.RightTrigger
    if (geo.l1Rect.inflate(8f).contains(pos)) return PointerControl.ButtonBit(GamepadState.BTN_L1)
    if (geo.r1Rect.inflate(8f).contains(pos)) return PointerControl.ButtonBit(GamepadState.BTN_R1)

    // 2. Center utility controls
    if (geo.selectRect.inflate(8f).contains(pos)) return PointerControl.ButtonBit(GamepadState.BTN_SELECT)
    if (geo.startRect.inflate(8f).contains(pos)) return PointerControl.ButtonBit(GamepadState.BTN_START)
    if (hypot(pos.x - geo.guideCenter.x, pos.y - geo.guideCenter.y) <= geo.guideRadius * 1.25f) {
        return PointerControl.ButtonBit(GamepadState.BTN_GUIDE)
    }

    // 3. L3 / R3 stick-click buttons
    if (hypot(pos.x - geo.l3Center.x, pos.y - geo.l3Center.y) <= geo.stickClickRadius * 1.35f) {
        return PointerControl.ButtonBit(GamepadState.BTN_L3)
    }
    if (hypot(pos.x - geo.r3Center.x, pos.y - geo.r3Center.y) <= geo.stickClickRadius * 1.35f) {
        return PointerControl.ButtonBit(GamepadState.BTN_R3)
    }

    // 4. D-Pad
    if (hypot(pos.x - geo.dpadCenter.x, pos.y - geo.dpadCenter.y) <= geo.dpadRadius * 1.15f) {
        return PointerControl.DPad
    }

    // 5. Face buttons diamond
    val faceHitRadius = geo.faceSpread + geo.faceBtnRadius * 1.25f
    if (hypot(pos.x - geo.faceCenter.x, pos.y - geo.faceCenter.y) <= faceHitRadius) {
        return PointerControl.FaceCluster
    }

    // 6. Floating Dynamic Analog Sticks (left half vs right half below shoulder bar)
    if (pos.y >= geo.height * 0.23f) {
        val isLeftZone = pos.x < geo.width * 0.50f
        val alreadyHeld = existing.any { it is PointerControl.FloatingStick && it.isLeft == isLeftZone }
        if (!alreadyHeld) {
            val pad = geo.stickOuterRadius * 0.72f
            val clampedAnchor = Offset(
                x = pos.x.coerceIn(pad, geo.width - pad),
                y = pos.y.coerceIn(geo.height * 0.30f, geo.height - pad)
            )
            return PointerControl.FloatingStick(isLeft = isLeftZone, anchor = clampedAnchor)
        }
    }
    return null
}

private fun resolveDpadBits(pos: Offset, center: Offset, radius: Float): Int {
    val dx = pos.x - center.x
    val dy = pos.y - center.y
    val dist = hypot(dx, dy)
    if (dist < radius * 0.18f) return 0
    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
    // 8-way directional sectors (45° each, 22.5° half-width)
    var mask = 0
    if (angleDeg in -157.5..-22.5) mask = mask or GamepadState.BTN_DPAD_UP
    if (angleDeg in 22.5..157.5) mask = mask or GamepadState.BTN_DPAD_DOWN
    if (angleDeg >= 112.5 || angleDeg <= -112.5) mask = mask or GamepadState.BTN_DPAD_LEFT
    if (angleDeg in -67.5..67.5) mask = mask or GamepadState.BTN_DPAD_RIGHT
    return mask
}

private fun resolveFaceBit(pos: Offset, geo: GamepadGeometry): Int {
    val centers = geo.faceButtonCenters()
    val nearest = centers.minByOrNull { (_, c) -> hypot(pos.x - c.x, pos.y - c.y) } ?: return 0
    val dist = hypot(pos.x - nearest.second.x, pos.y - nearest.second.y)
    return if (dist <= geo.faceBtnRadius * 1.55f) nearest.first else 0
}

private fun computeTriggerPressure(pos: Offset, rect: Rect): Int {
    // Sliding downward across trigger ramps smoothly from 45..255; tapping lower portion hits 255
    val fraction = ((pos.y - rect.top) / rect.height.coerceAtLeast(1f)).coerceIn(0.18f, 1f)
    return (fraction * 255f).roundToInt().coerceIn(0, 255)
}

private fun DrawScope.drawAnalogTrigger(
    rect: Rect,
    label: String,
    pressure: Int,
    accent: Color,
    paint: Paint
) {
    val fraction = (pressure / 255f).coerceIn(0f, 1f)
    val corner = CornerRadius(18f, 18f)

    // Translucent dark shell
    drawRoundRect(
        color = Color(0xAA0C1018),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner
    )

    // Live analog fill from top downward matching finger pressure
    if (fraction > 0.02f) {
        val fillHeight = rect.height * fraction
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.25f), accent.copy(alpha = 0.65f)),
                startY = rect.top,
                endY = rect.top + fillHeight
            ),
            topLeft = rect.topLeft,
            size = Size(rect.width, fillHeight),
            cornerRadius = corner
        )
    }

    drawRoundRect(
        color = if (pressure > 0) accent else accent.copy(alpha = 0.45f),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner,
        style = Stroke(width = if (pressure > 0) 3.2f else 1.8f)
    )

    val caption = if (pressure > 0) "$label ${(fraction * 100).roundToInt()}%" else label
    drawCenteredText(
        text = caption,
        center = rect.center,
        textSizePx = rect.height * 0.28f,
        color = if (pressure > 0) Color.White else accent,
        paint = paint
    )
}

private fun DrawScope.drawShoulderBumper(
    rect: Rect,
    label: String,
    pressed: Boolean,
    accent: Color,
    paint: Paint
) {
    val corner = CornerRadius(16f, 16f)
    drawRoundRect(
        color = if (pressed) accent.copy(alpha = 0.42f) else Color(0xAA0C1018),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner
    )
    drawRoundRect(
        color = if (pressed) accent else accent.copy(alpha = 0.42f),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner,
        style = Stroke(width = if (pressed) 3f else 1.8f)
    )
    drawCenteredText(
        text = label,
        center = rect.center,
        textSizePx = rect.height * 0.34f,
        color = if (pressed) Color.White else TextPrimary.copy(alpha = 0.9f),
        paint = paint
    )
}

private fun DrawScope.drawUtilityPill(
    rect: Rect,
    label: String,
    pressed: Boolean,
    accent: Color,
    paint: Paint
) {
    val corner = CornerRadius(rect.height / 2f, rect.height / 2f)
    drawRoundRect(
        color = if (pressed) accent.copy(alpha = 0.45f) else Color(0x990D1119),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner
    )
    drawRoundRect(
        color = if (pressed) accent else SubtleBorder.copy(alpha = 0.85f),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = corner,
        style = Stroke(width = if (pressed) 2.5f else 1.5f)
    )
    drawCenteredText(
        text = label,
        center = rect.center,
        textSizePx = rect.height * 0.36f,
        color = if (pressed) Color.White else TextMuted,
        paint = paint
    )
}

private fun DrawScope.drawGuideButton(
    center: Offset,
    radius: Float,
    label: String,
    pressed: Boolean,
    accent: Color,
    paint: Paint
) {
    drawCircle(
        color = if (pressed) accent.copy(alpha = 0.55f) else accent.copy(alpha = 0.14f),
        radius = radius,
        center = center
    )
    drawCircle(
        color = if (pressed) Color.White else accent.copy(alpha = 0.75f),
        radius = radius,
        center = center,
        style = Stroke(width = if (pressed) 3f else 2f)
    )
    drawCenteredText(
        text = label,
        center = center,
        textSizePx = radius * 0.75f,
        color = if (pressed) Color.White else accent,
        paint = paint
    )
}

private fun DrawScope.drawDPad(
    center: Offset,
    radius: Float,
    mask: Int,
    accent: Color
) {
    // Outer translucent housing ring
    drawCircle(
        color = Color(0x880B0F16),
        radius = radius * 1.06f,
        center = center
    )
    drawCircle(
        color = accent.copy(alpha = 0.28f),
        radius = radius * 1.06f,
        center = center,
        style = Stroke(width = 1.6f)
    )

    val armHalf = radius * 0.31f
    val armLen = radius * 0.94f

    val upActive = (mask and GamepadState.BTN_DPAD_UP) != 0
    val downActive = (mask and GamepadState.BTN_DPAD_DOWN) != 0
    val leftActive = (mask and GamepadState.BTN_DPAD_LEFT) != 0
    val rightActive = (mask and GamepadState.BTN_DPAD_RIGHT) != 0

    // Draw 4 directional arms
    val arms = listOf(
        Pair(Rect(center.x - armHalf, center.y - armLen, center.x + armHalf, center.y - armHalf * 0.6f), upActive),
        Pair(Rect(center.x - armHalf, center.y + armHalf * 0.6f, center.x + armHalf, center.y + armLen), downActive),
        Pair(Rect(center.x - armLen, center.y - armHalf, center.x - armHalf * 0.6f, center.y + armHalf), leftActive),
        Pair(Rect(center.x + armHalf * 0.6f, center.y - armHalf, center.x + armLen, center.y + armHalf), rightActive)
    )

    for ((rect, active) in arms) {
        drawRoundRect(
            color = if (active) accent.copy(alpha = 0.52f) else Color(0xCC161C27),
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = CornerRadius(10f, 10f)
        )
        drawRoundRect(
            color = if (active) accent else accent.copy(alpha = 0.42f),
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = CornerRadius(10f, 10f),
            style = Stroke(width = if (active) 2.8f else 1.5f)
        )
    }

    // Center pivot dimple
    drawCircle(
        color = Color(0xFF10151E),
        radius = armHalf * 0.72f,
        center = center
    )
}

private fun DrawScope.drawAnalogStick(
    anchor: Offset,
    knob: Offset,
    outerRadius: Float,
    thumbRadius: Float,
    active: Boolean,
    label: String,
    accent: Color,
    paint: Paint
) {
    // Outer translucent boundary ring
    drawCircle(
        color = if (active) accent.copy(alpha = 0.14f) else Color(0x770B0F17),
        radius = outerRadius,
        center = anchor
    )
    drawCircle(
        color = if (active) accent.copy(alpha = 0.85f) else accent.copy(alpha = 0.34f),
        radius = outerRadius,
        center = anchor,
        style = Stroke(width = if (active) 3f else 1.8f)
    )

    // Direction vector line when deflected
    if (active) {
        drawLine(
            color = accent.copy(alpha = 0.55f),
            start = anchor,
            end = knob,
            strokeWidth = 3f
        )
    }

    // Inner thumbstick cap
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                if (active) accent.copy(alpha = 0.55f) else Color(0xFF232B3A),
                if (active) accent.copy(alpha = 0.25f) else Color(0xDD111620)
            ),
            center = knob,
            radius = thumbRadius
        ),
        radius = thumbRadius,
        center = knob
    )
    drawCircle(
        color = if (active) Color.White else accent.copy(alpha = 0.65f),
        radius = thumbRadius,
        center = knob,
        style = Stroke(width = if (active) 3f else 2f)
    )
    drawCenteredText(
        text = label,
        center = knob,
        textSizePx = thumbRadius * 0.62f,
        color = if (active) Color.White else TextMuted,
        paint = paint
    )
}

private fun DrawScope.drawStickClickButton(
    center: Offset,
    radius: Float,
    label: String,
    pressed: Boolean,
    accent: Color,
    paint: Paint
) {
    drawCircle(
        color = if (pressed) accent.copy(alpha = 0.48f) else Color(0x990D1119),
        radius = radius,
        center = center
    )
    drawCircle(
        color = if (pressed) accent else SubtleBorder.copy(alpha = 0.85f),
        radius = radius,
        center = center,
        style = Stroke(width = if (pressed) 2.5f else 1.5f)
    )
    drawCenteredText(
        text = label,
        center = center,
        textSizePx = radius * 0.62f,
        color = if (pressed) Color.White else TextMuted,
        paint = paint
    )
}

private fun DrawScope.drawFaceButtons(
    geo: GamepadGeometry,
    mask: Int,
    isXbox: Boolean,
    paint: Paint
) {
    data class FaceSpec(val bit: Int, val center: Offset, val label: String, val color: Color)

    val centersMap = geo.faceButtonCenters().toMap()
    val specs = if (isXbox) {
        listOf(
            FaceSpec(GamepadState.BTN_A, centersMap.getValue(GamepadState.BTN_A), "A", GamepadFaceGreen),
            FaceSpec(GamepadState.BTN_B, centersMap.getValue(GamepadState.BTN_B), "B", GamepadFaceRed),
            FaceSpec(GamepadState.BTN_X, centersMap.getValue(GamepadState.BTN_X), "X", GamepadFaceBlue),
            FaceSpec(GamepadState.BTN_Y, centersMap.getValue(GamepadState.BTN_Y), "Y", GamepadFaceAmber)
        )
    } else {
        listOf(
            FaceSpec(GamepadState.BTN_A, centersMap.getValue(GamepadState.BTN_A), "✕", PlayStationBlue),
            FaceSpec(GamepadState.BTN_B, centersMap.getValue(GamepadState.BTN_B), "○", GamepadFaceRed),
            FaceSpec(GamepadState.BTN_X, centersMap.getValue(GamepadState.BTN_X), "□", GamepadFacePink),
            FaceSpec(GamepadState.BTN_Y, centersMap.getValue(GamepadState.BTN_Y), "△", GamepadFaceTeal)
        )
    }

    for (spec in specs) {
        val pressed = (mask and spec.bit) != 0
        val r = geo.faceBtnRadius
        if (pressed) {
            drawCircle(
                color = spec.color.copy(alpha = 0.25f),
                radius = r * 1.24f,
                center = spec.center
            )
        }
        drawCircle(
            color = if (pressed) spec.color.copy(alpha = 0.58f) else Color(0xBB0D1119),
            radius = r,
            center = spec.center
        )
        drawCircle(
            color = if (pressed) Color.White else spec.color.copy(alpha = 0.85f),
            radius = r,
            center = spec.center,
            style = Stroke(width = if (pressed) 3.4f else 2.2f)
        )
        drawCenteredText(
            text = spec.label,
            center = spec.center,
            textSizePx = r * 0.88f,
            color = if (pressed) Color.White else spec.color,
            paint = paint
        )
    }
}

private fun DrawScope.drawCenteredText(
    text: String,
    center: Offset,
    textSizePx: Float,
    color: Color,
    paint: Paint
) {
    paint.textSize = textSizePx.coerceAtLeast(14f)
    paint.color = color.toArgb()
    val metrics = paint.fontMetrics
    val baseline = center.y - (metrics.ascent + metrics.descent) / 2f
    drawContext.canvas.nativeCanvas.drawText(text, center.x, baseline, paint)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
