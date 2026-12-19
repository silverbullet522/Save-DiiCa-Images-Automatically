package io.github.silverbullet522.diica.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Item
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val RarityStyle.cardBack get() = when (this) {
    RarityStyle.Limited -> R.drawable.draw_limited
    RarityStyle.Ultra -> R.drawable.draw_ur
    RarityStyle.Super -> R.drawable.draw_sr
    RarityStyle.Rare -> R.drawable.draw_r
    RarityStyle.Normal -> R.drawable.draw_n
}

private fun Float.during(start: Float, duration: Float) = ((this - start) / duration).coerceIn(0f, 1f)

internal fun revealStart(index: Int, single: Boolean) = if (single) 0.28f else 0.165f + index * 0.059f
internal fun revealDuration(single: Boolean) = if (single) 0.36f else 0.15f

/** One clock drives every card. Only the two face changes need a recomposition. */
@Composable
internal fun DrawCard(
    item: Item, index: Int, single: Boolean, isNew: Boolean, progress: () -> Float,
    modifier: Modifier, onOpen: (() -> Unit)?,
) {
    val tier = remember(item.rarity) { rarityStyle(item.rarity) ?: RarityStyle.Normal }
    val start = revealStart(index, single)
    val duration = revealDuration(single)
    val colored by remember(progress) { derivedStateOf { progress() >= start - 0.085f } }
    val face by remember(progress) { derivedStateOf { progress() >= start + duration * 0.5f } }
    val back = if (colored) tier.cardBack else R.drawable.draw_sealed
    val target = if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "查看大图", onClick = onOpen)
        .clearAndSetSemantics {
            contentDescription = "第 ${index + 1} 张，${tier.code}，${item.title}" + if (isNew) "，新收集" else ""
        }
    else Modifier.clearAndSetSemantics { }
    val rare = tier == RarityStyle.Limited || tier == RarityStyle.Ultra
    val tint = when (tier) {
        RarityStyle.Super -> Color(0xFFFFA7EB)
        else -> tier.light
    }
    val rim = if (tier == RarityStyle.Limited) Brush.linearGradient(listOf(
        Color(0xFFFFD37D), Palette.Mint, Color(0xFF9FBDFF), Palette.Pink, Color(0xFFFFDB7B)))
    else Brush.linearGradient(listOf(tint, Color.White, tint))

    Box(modifier.drawBurst(tier, tint, progress, start + duration * 0.42f, if (single) 0.56f else 0.167f)
        .then(target), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val t = progress()
            val enter = LinearOutSlowInEasing.transform(t.during(if (single) 0f else index * 0.009f, 0.16f))
            val rotation = (1f - cos(t.during(start, duration) * PI).toFloat()) * 0.5f
            val punch = sin(t.during(start + duration * 0.45f, duration) * PI).toFloat()
            alpha = 0.2f + 0.8f * enter
            translationY = (1f - enter) * size.height * 0.21f - punch * size.height * 0.035f
            rotationZ = (if (index % 2 == 0) -8f else 8f) * (1f - enter)
            cameraDistance = size.height * 3.2f
            rotationY = faceAngle(rotation, face)
            scaleX = 0.74f + 0.26f * enter + punch * (if (rare) 0.095f else 0.042f)
            scaleY = scaleX
        }) {
            val shape = RoundedCornerShape(if (single) 14.dp else 6.dp)
            // Preload under the back while it is still sealed. The themed reverse is also a
            // fallback for unavailable artwork, so every pull is identifiable and can be opened.
            Box(Modifier.fillMaxSize().clip(shape).background(Palette.NightButton)
                .graphicsLayer { alpha = if (face) 1f else 0f }) {
                Image(painterResource(tier.cardBack), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                key(item.id) {
                    val context = LocalContext.current
                    val uri = item.mediumUri ?: item.smallUri ?: item.uri
                    var missing by remember(uri) { mutableStateOf(uri == null) }
                    if (missing) {
                        Text(item.title, Modifier.align(Alignment.Center).background(Palette.Night.copy(alpha = 0.84f))
                            .padding(4.dp), color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall)
                    } else {
                        AsyncImage(model = remember(uri) { ImageRequest.Builder(context).data(uri)
                            .memoryCacheKey(uri).build() }, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(), onError = { missing = true })
                    }
                }
            }
            if (!face) {
                Image(painterResource(back), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            } else {
                Box(Modifier.fillMaxSize().border(if (single || rare) 2.dp else 1.dp, rim, shape))
                if (isNew) {
                    val tag = RoundedCornerShape(7.dp, 7.dp, 7.dp, 1.dp)
                    Text("NEW", Modifier.align(Alignment.TopStart).offset(x = (-3).dp, y = (-5).dp)
                        .background(Brush.linearGradient(listOf(Color(0xFFFFEEA8), Color(0xFFFFAEAB))), tag)
                        .border(1.dp, Color(0xFFFFECBF), tag)
                        .padding(horizontal = if (single) 9.dp else 4.dp, vertical = 1.dp),
                        color = Color(0xFF4F2553), fontWeight = FontWeight.Black, maxLines = 1,
                        fontSize = if (single) 12.sp else 9.sp, lineHeight = if (single) 17.sp else 12.sp)
                }
                Row(Modifier.align(Alignment.BottomCenter).offset(y = if (single) 10.dp else 7.dp)
                    .background(Color(0xFF211835), RoundedCornerShape(20.dp))
                    .border(1.dp, rim, RoundedCornerShape(20.dp))
                    .padding(horizontal = if (single) 13.dp else 6.dp, vertical = if (single) 3.dp else 1.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (single || rare) Icon(painterResource(R.drawable.ic_glint), null,
                        modifier = Modifier.padding(end = 3.dp).size(if (single) 14.dp else 9.dp), tint = tint)
                    Text(if (!single && tier == RarityStyle.Limited) "LIM" else tier.code, fontWeight = FontWeight.Bold,
                        fontSize = if (single) 15.sp else 11.sp, lineHeight = if (single) 20.sp else 14.sp,
                        color = tint, maxLines = 1)
                }
            }
        }
    }
}

/** A finite ring of glints. Rare pulls add golden rays. Limited glints span the spectrum. */
private fun Modifier.drawBurst(
    tier: RarityStyle, tint: Color, progress: () -> Float, start: Float, duration: Float,
) = drawWithCache {
    val limited = tier == RarityStyle.Limited
    val rays = limited || tier == RarityStyle.Ultra
    val count = when {
        limited -> 32
        rays -> 24
        tier == RarityStyle.Super -> 16
        tier == RarityStyle.Rare -> 12
        else -> 8
    }
    val star = Path().apply {
        moveTo(0f, -1f)
        quadraticTo(0.08f, -0.12f, 0.78f, 0f)
        quadraticTo(0.08f, 0.12f, 0f, 1f)
        quadraticTo(-0.08f, 0.12f, -0.78f, 0f)
        quadraticTo(-0.08f, -0.12f, 0f, -1f)
        close()
    }
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val radius = size.height * 0.84f
    val glow = Brush.radialGradient(listOf(tint.copy(alpha = 0.54f), Color.Transparent),
        center = center, radius = radius.coerceAtLeast(1f))
    val beam = Path().apply {
        moveTo(center.x, center.y)
        lineTo(center.x - size.width * 0.045f, center.y - radius)
        lineTo(center.x + size.width * 0.045f, center.y - radius)
        close()
    }
    val beamLight = Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.85f)),
        startY = center.y - radius, endY = center.y)
    onDrawBehind {
        val t = (progress() - start) / duration
        if (t <= 0f || t >= 1f) return@onDrawBehind
        val alpha = sin(t * PI).toFloat()
        val travel = LinearOutSlowInEasing.transform(t)
        drawCircle(glow, radius, alpha = alpha)
        drawCircle(tint, radius * (0.26f + 0.56f * travel), alpha = alpha * 0.55f, style = Stroke(1.dp.toPx()))
        if (tier == RarityStyle.Super || rays) {
            drawCircle(Color.White, radius * (0.16f + 0.6f * travel), alpha = alpha * 0.8f, style = Stroke(0.7.dp.toPx()))
        }
        repeat(count) { i ->
            val angle = i * 360f / count + 20f * t
            val radians = angle * PI / 180.0
            if (rays) rotate(angle) { drawPath(beam, beamLight, alpha = alpha) }
            val distance = radius * (0.24f + travel * (0.48f + (i * 7 % 11) * 0.029f))
            val color = when {
                limited -> Color.hsv(angle % 360f, 0.47f, 1f)
                i % 3 == 0 -> Color.White
                else -> tint
            }
            val extent = size.width * (0.029f + (i % 4) * 0.011f) * alpha
            translate(center.x + cos(radians).toFloat() * distance, center.y + sin(radians).toFloat() * distance) {
                scale(extent, pivot = Offset.Zero) { drawPath(star, color, alpha = alpha) }
            }
        }
    }
}

/** One stage-wide flourish at the first appearance of the highest tier of this batch. */
internal fun Modifier.celebrateDraw(cards: List<Item>, progress: () -> Float): Modifier {
    val limited = cards.indexOfFirst { rarityStyle(it.rarity) == RarityStyle.Limited }
    val index = if (limited >= 0) limited else cards.indexOfFirst { rarityStyle(it.rarity) == RarityStyle.Ultra }
    if (index < 0) return this
    val start = revealStart(index, cards.size == 1) + revealDuration(cards.size == 1) * 0.36f
    val duration = minOf(1f - start, if (cards.size == 1) 0.55f else 0.37f)
    return drawWithCache {
        val origin = Offset(size.width / 2f, size.height * 0.52f)
        val radius = size.maxDimension * 0.85f
        val colors = if (limited >= 0) List(14) { Color.hsv(it / 14f * 360f, 0.56f, 1f) }
            else listOf(Color(0xFFFFCD51), Color(0xFFFFE8AF), Color(0xFFFF8C54))
        val rays = colors.map { color ->
            Brush.verticalGradient(listOf(Color.Transparent, color.copy(alpha = 0.38f), Color.Transparent),
                startY = origin.y - radius, endY = origin.y)
        }
        val beam = Path().apply {
            moveTo(origin.x, origin.y)
            lineTo(origin.x - radius * 0.085f, origin.y - radius)
            lineTo(origin.x + radius * 0.085f, origin.y - radius)
            close()
        }
        onDrawBehind {
            val t = (progress() - start) / duration
            if (t <= 0f || t >= 1f) return@onDrawBehind
            val strength = sin(PI * t).toFloat()
            repeat(28) { i ->
                rotate(i * 360f / 28f + 21f * t, origin) { drawPath(beam, rays[i % rays.size], strength) }
            }
            repeat(64) { i ->
                val angle = i * 2.4
                val distance = radius * (0.08f + (0.27f + (i % 8) * 0.06f) * LinearOutSlowInEasing.transform(t))
                val position = origin + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * distance
                val length = (if (i % 4 == 0) 5.dp else 2.dp).toPx() * strength
                val color = colors[i % colors.size]
                drawLine(color, position - Offset(0f, length), position + Offset(0f, length), 1.dp.toPx(), alpha = strength)
                drawLine(Color.White, position - Offset(length, 0f), position + Offset(length, 0f), 1.dp.toPx(), alpha = strength)
            }
        }
    }
}
