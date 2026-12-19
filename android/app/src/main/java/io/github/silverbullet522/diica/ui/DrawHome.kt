package io.github.silverbullet522.diica.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Collection

@Composable
internal fun GalleryModes(drawing: Boolean, onSelect: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
        .background(colors.surfaceContainerHigh, RoundedCornerShape(18.dp))
        .border(1.dp, colors.outlineVariant, RoundedCornerShape(18.dp)).padding(4.dp).selectableGroup()) {
        for (draw in listOf(false, true)) {
            val active = draw == drawing
            val bg = when {
                !active -> listOf(Color.Transparent, Color.Transparent)
                draw -> listOf(Color(0xFF362570), Color(0xFF83409A))
                else -> listOf(Color(0xFF5735C0), Color(0xFF7655D9))
            }
            val ink by animateColorAsState(if (active) Color.White else colors.onSurfaceVariant, tween(160))
            Row(Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(bg)).selectable(active, role = Role.Tab) { onSelect(draw) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(painterResource(if (draw) R.drawable.ic_glint else R.drawable.ic_gallery_grid), null,
                    Modifier.size(17.dp), tint = if (active && draw) Gold else ink)
                Spacer(Modifier.width(6.dp))
                Text(if (draw) "星光抽卡" else "看图图鉴", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, color = ink)
            }
        }
    }
}

@Composable
internal fun DrawTicket(saved: kotlin.collections.Collection<SavedPack>) {
    val motion = LocalGalleryMotion.current
    val fan = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(motion) {
        if (motion) fan.animateTo(1f, tween(520)) else fan.snapTo(1f)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(PanelShape).starStage(ticket = true)
        .padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.CenterStart) {
        val wide = maxWidth > 365.dp
        val cardWidth = (maxWidth * 0.175f).coerceIn(42.dp, 84.dp)
        Column(Modifier.fillMaxWidth(0.57f).heightIn(min = if (wide) 132.dp else 100.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            Text("DiiCa  ✦  STARLIGHT", color = Gold, style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text("星光抽卡", Modifier.semantics { heading() }, color = Color.White,
                fontWeight = FontWeight.ExtraBold, fontSize = if (wide) 31.sp else 26.sp, lineHeight = 34.sp)
            Text(if (saved.isEmpty()) "选择艺人，开启卡包" else "累计 ${saved.sumOf { it.total }} 抽 · 收集 ${saved.sumOf { it.found }} 款",
                color = Palette.NightText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.fillMaxWidth(0.42f).align(Alignment.CenterEnd), contentAlignment = Alignment.Center) {
            listOf(R.drawable.draw_r, R.drawable.draw_ur, R.drawable.draw_limited).forEachIndexed { i, art ->
                val side = when (i) { 0 -> -1; 1 -> 1; else -> 0 }
                Image(painterResource(art), null, Modifier.width(cardWidth).aspectRatio(CARD_RATIO).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0.9f)
                    translationX = size.width * side * 0.37f * fan.value
                    translationY = if (side == 0) -size.height * 0.045f else size.height * 0.035f
                    rotationZ = side * 19f * fan.value
                })
            }
        }
    }
}

@Composable
internal fun DrawPackControls(pack: Collection, saved: SavedPack?, onDraw: () -> Unit, onAlbum: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val total = saved?.pack?.itemCount ?: pack.itemCount
    val found = saved?.found ?: 0
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("集齐 $found / $total", color = colors.primary, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold)
        Text("累计 ${saved?.total ?: 0} 抽", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 9.dp).height(6.dp).clip(CircleShape).background(colors.outlineVariant)) {
        Box(Modifier.fillMaxWidth((found.toFloat() / total.coerceAtLeast(1)).coerceAtMost(1f))
            .height(6.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(colors.primary, Palette.Pink))))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onAlbum, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp)) {
            Text("抽卡图鉴", fontWeight = FontWeight.Bold)
        }
        DrawEntry(onDraw, Modifier.weight(1.1f))
    }
}
