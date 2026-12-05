package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TrackpadGridDot
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zero-recomposition Binary UDP Multi-Touch Trackpad Surface with integrated Live Screen overlay:
 * - Touch glow state is read exclusively inside the draw phase (0 composition/layout overhead at 120-240Hz!)
 * - 1-finger move: low-pass smoothed velocity-accelerated sub-pixel float delta streaming
 * - 1-finger quick tap: left click (rapid 2nd tap = double click)
 * - 2-finger vertical drag: smooth PC scroll wheel
 * - 2-finger pinch: PC zoom in / out + live screen zoom
 * - 2-finger quick tap: right click
 */
@Composable
fun TrackpadSurface(
    sensitivity: Float,
    showScreen: Boolean,
    screenFrame: Bitmap?,
    screenZoom: Float,
    isDragging: Boolean,
    onMove: (dx: Float, dy: Float) -> Unit,
    onScroll: (amount: Int) -> Unit,
    onPinchZoom: (zoomIn: Boolean) -> Unit,
    onClickAction: (cmd: String) -> Unit,
    onTapAutoType: () -> Unit,
    onExpandFullscreen: (() -> Unit)? = null,
    height: Dp? = 245.dp,
    modifier: Modifier = Modifier
) {
    val currentSensitivity by rememberUpdatedState(sensitivity)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnScroll by rememberUpdatedState(onScroll)
    val currentOnPinchZoom by rememberUpdatedState(onPinchZoom)
    val currentOnClickAction by rememberUpdatedState(onClickAction)
    val currentOnTapAutoType by rememberUpdatedState(onTapAutoType)

    // Draw-phase-only touch position state: NEVER read during composition so 120Hz glide stays 0-jank
    val activePointerPosState = remember { mutableStateOf<Offset?>(null) }
    var isTouching by remember { mutableStateOf(false) }
    var tapFlash by remember { mutableStateOf(false) }

    LaunchedEffect(tapFlash) {
        if (tapFlash) {
            delay(120L)
            tapFlash = false
        }
    }

    val borderColor by animateColorAsState(
        targetValue = when {
            tapFlash || isDragging -> ChampagneGold.copy(alpha = 0.8f)
            isTouching -> ChampagneGold.copy(alpha = 0.38f)
            else -> SubtleBorder
        },
        animationSpec = tween(120),
        label = "trackpadBorder"
    )

    val shape = RoundedCornerShape(14.dp)
    val sizedModifier = if (height != null) {
        modifier
            .fillMaxWidth()
            .height(height)
    } else {
        modifier.fillMaxSize()
    }

    Box(
        modifier = sizedModifier
            .testTag("trackpad_surface")
            .clip(shape)
            .background(ObsidianSurface)
            .border(1.dp, borderColor, shape)
            .pointerInput(Unit) {
                var lastSingleTapTime = 0L

                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    val startPositions = mutableMapOf<PointerId, Offset>(
                        firstDown.id to firstDown.position
                    )
                    var lastSinglePos = firstDown.position
                    var lastTwoMidY: Float? = null
                    var lastPinchDist: Float? = null
                    var maxPointerCount = 1
                    var totalTravel = 0f
                    var smoothVx = 0f
                    var smoothVy = 0f

                    isTouching = true
                    activePointerPosState.value = firstDown.position

                    while (true) {
                        val event = awaitPointerEvent()
                        val activeChanges = event.changes.filter { it.pressed }
                        val count = activeChanges.size

                        if (count > maxPointerCount) {
                            maxPointerCount = count
                        }

                        if (count == 0) {
                            isTouching = false
                            activePointerPosState.value = null
                            val elapsed = System.currentTimeMillis() - downTime
                            if (maxPointerCount == 1 && elapsed < 250L && totalTravel < 18f) {
                                tapFlash = true
                                val now = System.currentTimeMillis()
                                if (now - lastSingleTapTime < 280L) {
                                    currentOnClickAction("double_click")
                                    lastSingleTapTime = 0L
                                } else {
                                    currentOnClickAction("left_click")
                                    lastSingleTapTime = now
                                }
                                currentOnTapAutoType()
                            } else if (maxPointerCount >= 2 && elapsed < 300L && totalTravel < 28f) {
                                tapFlash = true
                                currentOnClickAction("right_click")
                            }
                            break
                        }

                        if (count == 1 && maxPointerCount == 1) {
                            val change = activeChanges[0]
                            val pos = change.position
                            activePointerPosState.value = pos
                            val rawDx = pos.x - lastSinglePos.x
                            val rawDy = pos.y - lastSinglePos.y
                            lastSinglePos = pos

                            if (abs(rawDx) > 0.12f || abs(rawDy) > 0.12f) {
                                change.consume()
                                totalTravel += hypot(rawDx, rawDy)
                                // Ultra-snappy response curve with minimal latency smoothing
                                smoothVx = smoothVx * 0.14f + rawDx * 0.86f
                                smoothVy = smoothVy * 0.14f + rawDy * 0.86f
                                val vel = hypot(smoothVx, smoothVy)
                                val accel = 1.0f + min(1.05f, vel * 0.048f)
                                val sens = currentSensitivity * accel * 0.72f

                                val dx = smoothVx * sens
                                val dy = smoothVy * sens
                                if (abs(dx) >= 0.05f || abs(dy) >= 0.05f) {
                                    currentOnMove(dx, dy)
                                }
                            }
                        } else if (count >= 2) {
                            val p1 = activeChanges[0].position
                            val p2 = activeChanges[1].position
                            activeChanges.forEach { it.consume() }

                            val midX = (p1.x + p2.x) / 2f
                            val midY = (p1.y + p2.y) / 2f
                            activePointerPosState.value = Offset(midX, midY)

                            val dist = hypot(p2.x - p1.x, p2.y - p1.y)
                            val prevDist = lastPinchDist
                            val prevMidY = lastTwoMidY

                            if (prevDist != null && prevMidY != null) {
                                val distDiff = dist - prevDist
                                val dy = midY - prevMidY
                                totalTravel += abs(dy) + abs(distDiff)

                                if (abs(distDiff) > 40f) {
                                    currentOnPinchZoom(distDiff > 0f)
                                    lastPinchDist = dist
                                } else if (abs(dy) > 3.2f) {
                                    val scrollAmount = (-dy * 2.8f).roundToInt()
                                    if (scrollAmount != 0) {
                                        currentOnScroll(scrollAmount)
                                    }
                                    lastTwoMidY = midY
                                }
                            } else {
                                lastPinchDist = dist
                                lastTwoMidY = midY
                            }
                        }

                        activeChanges.forEach { c ->
                            if (!startPositions.containsKey(c.id)) {
                                startPositions[c.id] = c.position
                            }
                        }
                    }
                }
            }
    ) {
        // Static dot-grid texture & precision gold corner reticles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val spacing = 22.dp.toPx()
            val dotRadius = 1.15.dp.toPx()
            var x = spacing / 2f
            while (x < size.width) {
                var y = spacing / 2f
                while (y < size.height) {
                    drawCircle(
                        color = TrackpadGridDot,
                        radius = dotRadius,
                        center = Offset(x, y)
                    )
                    y += spacing
                }
                x += spacing
            }

            val m = 12.dp.toPx()
            val len = 11.dp.toPx()
            val reticleColor = ChampagneGold.copy(alpha = 0.28f)
            val sw = 1.3.dp.toPx()
            drawLine(reticleColor, Offset(m, m), Offset(m + len, m), sw)
            drawLine(reticleColor, Offset(m, m), Offset(m, m + len), sw)
            drawLine(reticleColor, Offset(size.width - m, m), Offset(size.width - m - len, m), sw)
            drawLine(reticleColor, Offset(size.width - m, m), Offset(size.width - m, m + len), sw)
            drawLine(reticleColor, Offset(m, size.height - m), Offset(m + len, size.height - m), sw)
            drawLine(reticleColor, Offset(m, size.height - m), Offset(m, size.height - m - len), sw)
            drawLine(reticleColor, Offset(size.width - m, size.height - m), Offset(size.width - m - len, size.height - m), sw)
            drawLine(reticleColor, Offset(size.width - m, size.height - m), Offset(size.width - m, size.height - m - len), sw)
        }

        if (!showScreen) {
            Text(
                text = "2-Finger: Scroll / Pinch",
                color = TextMuted.copy(alpha = 0.55f),
                fontSize = 10.5.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 14.dp)
            )
            Text(
                text = "1-Finger: Glide / Tap",
                color = TextMuted.copy(alpha = 0.55f),
                fontSize = 10.5.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 10.dp, start = 14.dp)
            )
            Text(
                text = "2-Finger Tap: Right Click",
                color = TextMuted.copy(alpha = 0.55f),
                fontSize = 10.5.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 10.dp, end = 26.dp)
            )
        }

        if (showScreen) {
            if (screenFrame != null) {
                Image(
                    bitmap = screenFrame.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_live_screen),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = screenZoom
                            scaleY = screenZoom
                        }
                )
            } else {
                Text(
                    text = "Streaming live PC screen...",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (onExpandFullscreen != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xBF12151C))
                        .border(1.dp, ChampagneGoldBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onExpandFullscreen)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("expand_screen_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = stringResource(R.string.action_expand_screen),
                        tint = ChampagneGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.action_expand_screen),
                        color = ChampagneGold,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Draw-phase-only radial Champagne Gold touch glow (zero composition jank!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pos = activePointerPosState.value ?: return@Canvas
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ChampagneGold.copy(alpha = 0.34f),
                        Color.Transparent
                    ),
                    center = pos,
                    radius = 44.dp.toPx()
                ),
                center = pos,
                radius = 44.dp.toPx()
            )
            drawCircle(
                color = ChampagneGold.copy(alpha = 0.85f),
                radius = 4.dp.toPx(),
                center = pos
            )
        }

        if (isDragging) {
            Text(
                text = "DRAG LOCK ACTIVE",
                color = ChampagneGold,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC15181F))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
