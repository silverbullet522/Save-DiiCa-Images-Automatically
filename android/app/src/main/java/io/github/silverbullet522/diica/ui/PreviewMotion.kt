package io.github.silverbullet522.diica.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.Viewport
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.spatial.CoordinateSpace

internal fun Modifier.deckPage(pager: PagerState, page: Int) = graphicsLayer {
    val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
    cameraDistance = size.width * 4f
    rotationY = -12f * offset
    alpha = 1f - abs(offset) * 0.32f
    scaleX = 1f - abs(offset) * 0.078f
    scaleY = scaleX
}

/** Each side faces the viewer on its own half of the turn. Never mirror the artwork. */
internal fun faceAngle(progress: Float, back: Boolean): Float = 180f * progress - if (back) 180f else 0f

internal fun Modifier.flipFace(phase: Animatable<Float, AnimationVector1D>, back: Boolean) = graphicsLayer {
    val progress = phase.value
    val angle = faceAngle(progress, back)
    val edge = sin(PI * progress).toFloat().coerceIn(0f, 1f)
    cameraDistance = size.maxDimension * 3.2f
    alpha = if (abs(angle) < 90f) 1f else 0f
    rotationY = angle
    rotationZ = -3f * edge
    scaleX = 1f - 0.15f * edge
    scaleY = scaleX
}

/** Fit the rotated bounding box, accounting for the new viewport already measured by rotateCard. */
internal fun turnScale(width: Float, height: Float, ratio: Float, degrees: Float, turns: Int): Float {
    if (width <= 0f || height <= 0f || !ratio.isFinite() || ratio <= 0f || degrees == turns * 90f) return 1f
    val radians = (degrees % 180f) * PI / 180.0
    val c = abs(cos(radians)).toFloat()
    val s = abs(sin(radians)).toFloat()
    val actual = minOf(width / (ratio * c + s), height / (ratio * s + c))
    val target = if (turns % 2 == 0) minOf(width / ratio, height) else minOf(height / ratio, width)
    return actual / target
}

@OptIn(ExperimentalTelephotoApi::class)
internal fun Modifier.turnFace(
    angle: Animatable<Float, AnimationVector1D>, turns: Int, zoomable: ZoomableState,
) = graphicsLayer {
    rotationZ = angle.value - turns * 90f
    if (rotationZ == 0f) {
        scaleX = 1f
        scaleY = 1f
    } else {
        val content = with(zoomable.coordinateSystem) { unscaledContentBounds.sizeIn(CoordinateSpace.Viewport) }
        val ratio = if (content.isSpecified && content.height > 0f) content.width / content.height else CARD_RATIO
        scaleX = turnScale(size.width, size.height, ratio, angle.value, turns)
        scaleY = scaleX
    }
}

/** Only visible during a flip. Use Telephoto's exact image bounds, including pan and pinch. */
@OptIn(ExperimentalTelephotoApi::class)
internal fun Modifier.turnReflection(phase: Animatable<Float, AnimationVector1D>, zoomable: ZoomableState) =
    drawWithCache {
        val beam = (size.width * 0.6f).coerceAtLeast(1f)
        val highlight = Brush.linearGradient(
            0f to Color.Transparent, 0.28f to Palette.Mint.copy(alpha = 0.12f),
            0.5f to Color.White.copy(alpha = 0.35f), 0.64f to Palette.Pink.copy(alpha = 0.14f),
            1f to Color.Transparent, start = Offset.Zero, end = Offset(beam, beam * 0.35f))
        onDrawWithContent {
            drawContent()
            val progress = phase.value
            if (progress > 0f && progress < 1f) {
                val image = with(zoomable.coordinateSystem) { contentBounds.rectIn(CoordinateSpace.Viewport) }
                if (image.isEmpty) return@onDrawWithContent
                val x = (size.width + size.height * 0.35f + beam * 1.2f) * ((progress * 2f) % 1f) - beam * 1.2f
                clipRect(image.left, image.top, image.right, image.bottom) {
                    translate(left = x) { drawRect(highlight, topLeft = Offset(-x, 0f), size = size) }
                    drawRect(Palette.Lavender, image.topLeft, image.size,
                        alpha = sin(PI * progress).toFloat() * 0.76f, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
