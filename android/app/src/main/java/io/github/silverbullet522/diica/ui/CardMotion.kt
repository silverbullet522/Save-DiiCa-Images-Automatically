package io.github.silverbullet522.diica.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Only deal the first few cards. Lazy item keys keep each entrance consumed on return. */
@Composable
internal fun Modifier.cardEntrance(index: Int, gridState: LazyGridState? = null): Modifier {
    if (index !in 0..11) return this
    val enabled = LocalGalleryMotion.current
    var consumed by rememberSaveable { mutableStateOf(!enabled || gridState?.isScrollInProgress == true) }
    var entering by remember { mutableStateOf(!consumed) }
    if (!enabled || !entering) return this

    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Consume up front so a fling that disposes this cell mid-animation cannot replay it.
        consumed = true
        progress.animateTo(1f, tween(durationMillis = 310, delayMillis = index.coerceAtMost(7) * 24,
            easing = LinearOutSlowInEasing))
        entering = false
    }
    return graphicsLayer {
        val rest = 1f - progress.value
        alpha = 1f - 0.76f * rest
        translationY = 18.dp.toPx() * rest
        rotationZ = (if (index % 2 == 0) -1.4f else 1.4f) * rest
        scaleX = 1f - 0.04f * rest
        scaleY = scaleX
    }
}

/** Press and selection share one spring. Recycled cards never bounce just because they were checked. */
@Composable
internal fun Modifier.cardPress(source: MutableInteractionSource, selected: Boolean = false): Modifier {
    if (!LocalGalleryMotion.current) return this
    val pressed by source.collectIsPressedAsState()
    val scale = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(selected) }
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(pressed, selected) {
        val changed = selected != previous
        previous = selected
        if (!pressed && !changed && !moving) return@LaunchedEffect
        moving = true
        if (pressed) {
            scale.animateTo(0.965f, tween(88))
        } else {
            if (changed) scale.animateTo(if (selected) 0.96f else 0.98f, tween(60))
            scale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 530f, visibilityThreshold = 0.0008f))
            moving = false
        }
    }
    if (!moving) return this
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scaleX
        rotationX = (1f - scaleX) * 40f
        cameraDistance = 16.dp.toPx()
    }
}

/** A single diagonal glint, clipped by the artwork shape. The shader is reused across frames. */
@Composable
internal fun Modifier.foilSweep(
    accent: Color,
    selected: Boolean = false,
    reveal: Boolean = false,
): Modifier {
    if (!LocalGalleryMotion.current) return this
    var shown by rememberSaveable { mutableStateOf(false) }
    var previous by remember { mutableStateOf(selected) }
    var running by remember { mutableStateOf(false) }
    val phase = remember { Animatable(0f) }
    LaunchedEffect(selected, reveal) {
        val picked = selected && !previous
        previous = selected
        if (picked || (reveal && !shown)) {
            shown = true
            phase.snapTo(0f)
            running = true
            phase.animateTo(1f, tween(if (picked) 520 else 840, delayMillis = if (picked) 0 else 140,
                easing = FastOutSlowInEasing))
        }
        running = false
    }
    if (!running) return this
    return drawWithCache {
        val beam = (size.width * 0.49f).coerceAtLeast(1f)
        val foil = Brush.linearGradient(
            0f to Color.Transparent,
            0.21f to Palette.Mint.copy(alpha = 0.12f),
            0.38f to accent.copy(alpha = 0.23f),
            0.5f to Color.White.copy(alpha = 0.42f),
            0.55f to Color.White.copy(alpha = 0.18f),
            0.73f to Palette.Pink.copy(alpha = 0.13f),
            1f to Color.Transparent,
            start = Offset.Zero, end = Offset(beam, beam * 0.4f),
        )
        val travel = size.width + size.height * 0.4f + beam * 1.2f
        onDrawWithContent {
            drawContent()
            val x = phase.value * travel - beam * 1.2f
            translate(left = x) {
                drawRect(foil, topLeft = Offset(-x, 0f), size = size)
            }
        }
    }
}
