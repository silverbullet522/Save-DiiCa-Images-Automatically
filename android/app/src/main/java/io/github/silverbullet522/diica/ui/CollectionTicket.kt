package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.silverbullet522.diica.R

/** The ticket stub, artwork and labels are independent so text stays sharp at any display density. */
@Composable
internal fun CollectionTicket(count: String) {
    val dark = LocalGalleryDark.current
    val edge = if (dark) Color(0xFF111552) else Color(0xFFEDE3FF)
    val paper = if (dark) Color(0xFF3C235F) else Color(0xFFFFE6F0)
    val accent = if (dark) Color(0xFFFFD382) else Color(0xFF6238B7)
    val foreground = if (dark) Color.White else Palette.Ink
    val image = if (dark) R.drawable.collection_night else R.drawable.collection_stage
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.horizontalGradient(0f to paper, 0.5f to edge, 1f to edge)),
        contentAlignment = Alignment.CenterStart) {
        val height = (maxWidth * 0.36f).coerceIn(112.dp, 174.dp)
        val artWidth = minOf(height * 1.5f, maxWidth * 0.54f)
        val fontScale = LocalDensity.current.fontScale
        val roomForGlints = maxWidth >= 328.dp * fontScale
        val titleSize = when {
            maxWidth < 320.dp -> 23.sp
            maxWidth < 500.dp -> 27.sp
            else -> 34.sp
        }
        Box(Modifier.matchParentSize()) {
            Box(Modifier.align(Alignment.CenterEnd).width(artWidth).fillMaxHeight()) {
                Image(painterResource(image), null, Modifier.fillMaxSize(),
                    contentScale = if (fontScale > 1.25f) ContentScale.Fit else ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to edge, 0.24f to edge.copy(alpha = 0f), 1f to edge.copy(alpha = 0f))))
            }
            TicketStub(Modifier.width(30.dp).fillMaxHeight(), accent)
            if (roomForGlints) {
                Icon(painterResource(R.drawable.ic_glint), null,
                    Modifier.align(Alignment.TopCenter).padding(top = 13.dp, end = 24.dp).size(10.dp),
                    tint = if (dark) Palette.Lavender else Palette.Pink)
                Icon(painterResource(R.drawable.ic_glint), null,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp, end = 45.dp).size(13.dp),
                    tint = if (dark) Palette.Mint else Color.White)
            }
        }
        Column(Modifier.widthIn(max = maxWidth - artWidth * 0.83f).heightIn(min = height)
            .padding(start = 41.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(15.dp), tint = accent)
                Spacer(Modifier.width(5.dp))
                Text("DiiCa LIVE", color = accent, style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
            }
            Text("艺人图鉴", Modifier.padding(vertical = 5.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                fontSize = titleSize, color = foreground)
            Text(count, color = if (dark) Palette.NightText else accent, style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

private val bars = intArrayOf(2, 1, 1, 2, 3, 1, 2, 1, 1, 1, 3, 1, 2, 1, 1, 3, 2, 1, 1, 2)

@Composable
private fun TicketStub(modifier: Modifier, accent: Color) {
    val background = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val x = size.width - 1.dp.toPx()
        val radius = 6.dp.toPx()
        drawLine(accent.copy(alpha = 0.45f), Offset(x, radius), Offset(x, size.height - radius),
            strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
        drawCircle(background, radius, Offset(x, 0f))
        drawCircle(background, radius, Offset(x, size.height))
        val unit = minOf(1.65.dp.toPx(), size.height * 0.62f / (bars.sum() + bars.size))
        var y = (size.height - (bars.sum() + bars.size) * unit) / 2
        for (bar in bars) {
            val thickness = bar * unit
            val mid = y + thickness / 2
            drawLine(accent.copy(alpha = 0.52f), Offset(9.dp.toPx(), mid), Offset(21.dp.toPx(), mid), thickness)
            y += thickness + unit
        }
    }
}
