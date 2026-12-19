package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.formatPublicDate

const val COVER_RATIO = 1440f / 818f

@Composable
fun PacksScreen(
    viewModel: GalleryViewModel,
    actions: AppActions,
    artistKey: String,
    onBack: () -> Unit,
    onOpen: (Collection) -> Unit,
) {
    val artist = viewModel.artist(artistKey)
    val packState = viewModel.packList(artistKey)
    val packs = packState.packs.orEmpty()
    val status by viewModel.download.collectAsState()
    // Keyed on packState too: a refresh drops the old list, and this asks for a new one.
    LaunchedEffect(artist, packState) { if (artist != null) viewModel.requestPacks(artistKey) }
    val selected = viewModel.selectedPacks[artistKey].orEmpty()
    val gridState = rememberLazyGridState()
    Scaffold(
        topBar = { AppTopBar("艺人卡包", onBack = onBack, onSaveLocation = actions.showSaveLocation) },
        bottomBar = {
            Column {
                DownloadPanel(status, viewModel::cancelDownload, viewModel::dismissDownload)
                if (artist != null) {
                    val chosen = packs.filter { it.id in selected }
                    SelectionBar(
                        text = if (packState.packs != null) "已选 ${chosen.size} / ${packs.size} 个卡包"
                            else "已选 ${chosen.size} 个卡包",
                        highlighted = chosen.isNotEmpty(),
                        selectedLabel = "下载已选",
                        selectedEnabled = chosen.isNotEmpty() && !status.running,
                        onSelected = { actions.download { viewModel.downloadPacks(chosen) } },
                        allLabel = "全部下载",
                        allEnabled = packs.isNotEmpty() && !status.running,
                        onAll = { actions.download { viewModel.downloadPacks(packs) } },
                    )
                }
            }
        },
    ) { padding ->
        if (artist == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (viewModel.catalogLoading) CircularProgressIndicator() else Text("找不到这位艺人。")
            }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            state = gridState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                val colors = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.tertiaryContainer)))
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ArtistAvatar(artist.name, artist.avatarUri, Modifier.size(72.dp))
                    Spacer(Modifier.width(14.dp))
                    SectionTitle(artist.name, when {
                        packState.packs != null -> "共 ${packs.size} 个卡包"
                        packState.loading -> "正在读取卡包…"
                        else -> null
                    })
                }
            }
            packState.error?.let { error ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NoticeCard("卡包列表读取失败：$error", onRetry = { viewModel.requestPacks(artistKey) })
                }
            }
            if (packState.packs != null && packs.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NoticeCard("这位艺人暂无公开卡包。", onRetry = null, alert = false)
                }
            }
            if (packState.loading) {
                items(3) {
                    Column {
                        Placeholder(Modifier.fillMaxWidth().aspectRatio(COVER_RATIO))
                        Spacer(Modifier.height(12.dp))
                        Placeholder(Modifier.fillMaxWidth(0.7f).height(18.dp))
                        Spacer(Modifier.height(8.dp))
                        Placeholder(Modifier.fillMaxWidth(0.4f).height(12.dp))
                    }
                }
            }
            items(packs, key = { it.id }) { pack ->
                PackCard(pack, pack.id in selected, onOpen = { onOpen(pack) },
                    onToggle = { viewModel.togglePack(artistKey, pack.id) })
            }
        }
    }
}

@Composable
private fun PackCard(pack: Collection, selected: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (selected) BorderStroke(2.dp, Palette.Pink) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box {
            AsyncImage(
                model = pack.previewUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            CheckCircle(selected, pack.title, onToggle, Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(pack.title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TypeChip("${pack.itemCount} 张")
                Text(formatPublicDate(pack.publishedAtMs), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
