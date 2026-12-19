package io.github.silverbullet522.diica.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.download.DownloadStatus
import io.github.silverbullet522.diica.download.ROOT_FOLDER

/**
 * Round selection checkbox: an outline when off, pink with a tick when on.
 * overlay draws a translucent backing and white ring so it reads on top of artwork.
 */
@Composable
fun CheckCircle(selected: Boolean, title: String, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = "选择下载 $title" }
            .toggleable(selected, role = Role.Checkbox) { onToggle() },
        contentAlignment = Alignment.Center,
    ) {
        val scale by animateFloatAsState(if (selected) 1.1f else 1f,
            if (LocalGalleryMotion.current) spring(dampingRatio = 0.45f, stiffness = 480f) else snap(),
            label = "Selection")
        Canvas(Modifier.size(24.dp).scale(scale)) {
            val radius = size.minDimension / 2
            drawCircle(if (selected) Palette.Pink else Palette.Night.copy(alpha = 0.36f), radius)
            drawCircle(Color.White, radius - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            if (selected) {
                val path = Path().apply {
                    moveTo(size.width * 0.29f, size.height * 0.51f)
                    lineTo(size.width * 0.45f, size.height * 0.67f)
                    lineTo(size.width * 0.73f, size.height * 0.36f)
                }
                drawPath(path, Palette.Ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun TypeChip(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Text(text, Modifier.padding(horizontal = 7.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
    }
}

/** Independent from the surrounding card. The touch target stays 48dp, including on the grid. */
@Composable
fun ArtistFavorite(artist: ArtistRecord, modifier: Modifier = Modifier, corner: Boolean = false) {
    val settings = LocalGalleryPreferences.current
    val favorite = artist.key in settings.favoriteKeys
    val colors = MaterialTheme.colorScheme
    val motion = LocalGalleryMotion.current
    val scale by animateFloatAsState(if (favorite) 1.12f else 1f,
        if (motion) spring(dampingRatio = Spring.DampingRatioMediumBouncy) else snap(),
        label = "Favorite heart")
    val burst = remember(artist.key) { Animatable(1f) }
    var previous by remember(artist.key) { mutableStateOf(favorite) }
    LaunchedEffect(favorite, motion) {
        val added = favorite && !previous
        previous = favorite
        if (added && motion) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(460))
        } else burst.snapTo(1f)
    }
    Box(modifier.size(48.dp).clip(CircleShape)
        .semantics { contentDescription = if (favorite) "取消收藏 ${artist.name}" else "收藏 ${artist.name}" }
        .toggleable(favorite, role = Role.Checkbox) { settings.toggleFavorite(artist.key) },
        contentAlignment = Alignment.Center) {
        Box(Modifier.offset(x = if (corner) 5.dp else 0.dp, y = if (corner) (-5).dp else 0.dp)
            .size(if (corner) 28.dp else 38.dp)
            .drawBehind {
                val t = burst.value
                if (t < 1f) {
                    val radius = size.minDimension * (0.37f + 0.27f * t)
                    repeat(8) { i ->
                        rotate(22.5f + i * 45f) {
                            drawCircle(if (i % 2 == 0) colors.tertiary else colors.primary,
                                radius = 1.6.dp.toPx() * (1f - t), center = center + Offset(0f, radius))
                        }
                    }
                }
            }
            .shadow(2.dp, CircleShape)
            .background(if (favorite) colors.tertiaryContainer else colors.surface, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null,
                Modifier.size(if (corner) 17.dp else 22.dp).scale(scale),
                tint = if (favorite) colors.tertiary else colors.onSurfaceVariant)
        }
    }
}

/** A circular avatar with the first letter showing until (or unless) the image loads. */
@Composable
fun ArtistAvatar(name: String, uri: String?, modifier: Modifier = Modifier) {
    val ring = Brush.sweepGradient(listOf(Palette.Pink, Palette.Lavender, Palette.Mint, Palette.Lavender, Palette.Pink))
    Box(modifier.border(2.dp, ring, CircleShape).padding(5.dp)
        .clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clearAndSetSemantics {},
        contentAlignment = Alignment.Center) {
        Text(name.take(1), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.SemiBold)
        if (uri != null) {
            AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
fun NoticeCard(message: String, onRetry: (() -> Unit)?, alert: Boolean = true, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (alert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (alert) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                Spacer(Modifier.width(12.dp))
            }
            Text(message, Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium,
                color = if (alert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            if (onRetry != null) TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)?,
    onSaveLocation: (() -> Unit)?,
    onRefresh: (() -> Unit)? = null,
    showLogo: Boolean = false,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showLogo) {
                    Image(painterResource(R.drawable.app_logo), contentDescription = null,
                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)))
                    Spacer(Modifier.width(10.dp))
                }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
                    style = if (showLogo) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            }
        },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        },
        actions = {
            ThemeMenu()
            if (onRefresh != null) IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新列表")
            }
            if (onSaveLocation == null) DrawSoundToggle()
            else IconButton(onClick = onSaveLocation) {
                Icon(painterResource(R.drawable.ic_gallery_folder), contentDescription = "保存位置",
                    tint = MaterialTheme.colorScheme.primary)
            }
        },
    )
}

@Composable
private fun ThemeMenu() {
    val settings = LocalGalleryPreferences.current
    var expanded by remember { mutableStateOf(false) }
    val dark = LocalGalleryDark.current
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(if (dark) R.drawable.ic_theme_night else R.drawable.ic_theme_day),
                contentDescription = "切换主题，当前${settings.theme.label}",
                tint = if (dark) Color(0xFFFFDA91) else MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(18.dp), containerColor = MaterialTheme.colorScheme.surface) {
            GalleryTheme.entries.forEach { theme ->
                val icon = when (theme) {
                    GalleryTheme.SYSTEM -> R.drawable.ic_theme_system
                    GalleryTheme.DAY -> R.drawable.ic_theme_day
                    GalleryTheme.NIGHT -> R.drawable.ic_theme_night
                }
                val selected = settings.theme == theme
                val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                DropdownMenuItem(
                    text = { Text(theme.label, color = tint) },
                    leadingIcon = { Icon(painterResource(icon), null, tint = tint) },
                    trailingIcon = { if (selected) Icon(Icons.Default.Check, "已选中", tint = tint) },
                    onClick = { settings.chooseTheme(theme); expanded = false })
            }
        }
    }
}

/** Download progress (with cancel) while running, then the result until dismissed. */
@Composable
fun DownloadPanel(status: DownloadStatus, onCancel: () -> Unit, onDismiss: () -> Unit) {
    if (!status.running && status.summary == null) return
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(10.dp), shape = RoundedCornerShape(18.dp),
        color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_stat_download), null, tint = colors.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (status.running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(status.message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (status.total > 0) Text("${status.done} / ${status.total}", Modifier.padding(start = 6.dp),
                            style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                    Spacer(Modifier.height(6.dp))
                    val track = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)
                    if (status.total > 0) {
                        val progress by animateFloatAsState((status.done.toFloat() / status.total).coerceIn(0f, 1f),
                            if (LocalGalleryMotion.current) tween(210) else snap(), label = "Download progress")
                        LinearProgressIndicator(progress = { progress },
                            modifier = track, trackColor = colors.primaryContainer)
                    } else LinearProgressIndicator(modifier = track, trackColor = colors.primaryContainer)
                } else {
                    Text(status.summary.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (status.running) TextButton(onClick = onCancel) { Text("取消") }
            else IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭") }
        }
    }
}

/** The selection count with "download selected" and "download all" actions. */
@Composable
fun SelectionBar(
    text: String,
    highlighted: Boolean,
    selectedLabel: String,
    selectedEnabled: Boolean,
    onSelected: () -> Unit,
    allLabel: String,
    allEnabled: Boolean,
    onAll: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            val stacked = maxWidth < 314.dp * LocalDensity.current.fontScale
            val count: @Composable (Modifier) -> Unit = { modifier ->
                Text(text, modifier, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column {
                if (stacked) count(Modifier.padding(bottom = 4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!stacked) count(Modifier.weight(1f))
                    val action = if (stacked) Modifier.weight(1f) else Modifier
                    val insets = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    val shape = RoundedCornerShape(14.dp)
                    val primary = ButtonDefaults.buttonColors()
                    val secondary = ButtonDefaults.filledTonalButtonColors()
                    Button(onClick = onSelected, modifier = action, enabled = selectedEnabled, shape = shape,
                        colors = if (highlighted) primary else secondary, contentPadding = insets) { Text(selectedLabel) }
                    Button(onClick = onAll, modifier = action, enabled = allEnabled, shape = shape,
                        colors = if (highlighted) secondary else primary, contentPadding = insets) { Text(allLabel) }
                }
            }
        }
    }
}

@Composable
fun FailuresDialog(status: DownloadStatus, onDismiss: () -> Unit) {
    if (!status.showFailures) return
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
        title = { Text("部分图片未下载") },
        text = { Text((listOf(status.summary ?: "") + status.failures).joinToString("\n"),
            Modifier.verticalScroll(rememberScrollState())) },
    )
}

/** "内部存储/Pictures/DiiCa Images" for a picked folder tree. */
fun treeLabel(tree: Uri?): String? {
    tree ?: return null
    val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return tree.toString()
    val volume = id.substringBefore(':')
    val path = id.substringAfter(':', "")
    val base = (if (volume == "primary") "内部存储" else "存储卡") + if (path.isNotEmpty()) "/$path" else ""
    return if (path.substringAfterLast('/') == ROOT_FOLDER) base else "$base/$ROOT_FOLDER"
}

@Composable
fun SaveLocationDialog(tree: Uri?, onChange: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_gallery_folder), null, tint = MaterialTheme.colorScheme.primary) },
        confirmButton = { TextButton(onClick = { onDismiss(); onChange() }) { Text("更改位置") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        title = { Text("保存位置") },
        text = { Text(treeLabel(tree) ?: "尚未选择。第一次下载时会请你选择一个文件夹。") },
    )
}

/** A grey rounded block standing in for content while it loads. */
@Composable
fun Placeholder(modifier: Modifier, circle: Boolean = false) {
    Box(modifier.clip(if (circle) CircleShape else RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
}
