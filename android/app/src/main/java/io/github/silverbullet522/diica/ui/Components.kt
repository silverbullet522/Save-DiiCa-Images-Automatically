package io.github.silverbullet522.diica.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.download.DownloadStatus
import io.github.silverbullet522.diica.download.ROOT_FOLDER

/**
 * Round selection checkbox: an outline when off, pink with a tick when on.
 * overlay draws a translucent backing and white ring so it reads on top of artwork.
 */
@Composable
fun CheckCircle(selected: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, overlay: Boolean = false) {
    val outline = if (overlay) Color.White else MaterialTheme.colorScheme.outline
    val fill = if (overlay) Color.Black.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClickLabel = if (selected) "取消选择" else "选择下载", onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val radius = size.minDimension / 2
            if (selected) {
                drawCircle(Palette.Pink, radius)
                val path = Path().apply {
                    moveTo(size.width * 0.29f, size.height * 0.51f)
                    lineTo(size.width * 0.45f, size.height * 0.67f)
                    lineTo(size.width * 0.73f, size.height * 0.36f)
                }
                drawPath(path, Palette.Ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                drawCircle(fill, radius)
                drawCircle(outline, radius - 0.75.dp.toPx(), style = Stroke((if (overlay) 2.dp else 1.5.dp).toPx()))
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

/** A circular avatar with the first letter showing until (or unless) the image loads. */
@Composable
fun ArtistAvatar(name: String, uri: String?, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(name.take(1), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold)
        if (uri != null) {
            AsyncImage(model = uri, contentDescription = name, contentScale = ContentScale.Crop,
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
                Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.AlertDot))
                Spacer(Modifier.width(12.dp))
            }
            Text(message, Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
            if (onRetry != null) TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)?,
    onSaveLocation: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    showLogo: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showLogo) {
                    Image(painterResource(R.drawable.app_logo), contentDescription = null,
                        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(10.dp))
                }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                    color = if (showLogo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        },
        actions = {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "更多") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (onRefresh != null) DropdownMenuItem(text = { Text("刷新列表") }, onClick = { menu = false; onRefresh() })
                DropdownMenuItem(text = { Text("保存位置") }, onClick = { menu = false; onSaveLocation() })
            }
        },
    )
}

/** Download progress (with cancel) while running, then the result until dismissed. */
@Composable
fun DownloadPanel(status: DownloadStatus, onCancel: () -> Unit, onDismiss: () -> Unit) {
    if (!status.running && status.summary == null) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (status.running) {
                        val fraction = if (status.total > 0) status.done.toFloat() / status.total else 0f
                        LinearProgressIndicator(progress = { fraction }, color = Palette.Cyan,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                        Spacer(Modifier.height(6.dp))
                        Row {
                            Text(status.message, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (status.total > 0) Text("（${status.done}/${status.total}）", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text(status.summary ?: "", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (status.running) TextButton(onClick = onCancel) { Text("取消") }
                else IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭") }
            }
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
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                color = if (highlighted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onSelected, enabled = selectedEnabled) { Text(selectedLabel, maxLines = 1) }
            Button(onClick = onAll, enabled = allEnabled) { Text(allLabel, maxLines = 1) }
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
        text = { Text((listOf(status.summary ?: "") + status.failures).joinToString("\n")) },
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
        confirmButton = { TextButton(onClick = { onDismiss(); onChange() }) { Text("更改位置") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        title = { Text("保存位置") },
        text = { Text(treeLabel(tree) ?: "尚未选择。第一次下载时会请你选择一个文件夹。") },
    )
}

/** A small headline with a muted line under it. */
@Composable
fun SectionTitle(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A grey rounded block standing in for content while it loads. */
@Composable
fun Placeholder(modifier: Modifier, circle: Boolean = false) {
    Box(modifier.clip(if (circle) CircleShape else RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
}
