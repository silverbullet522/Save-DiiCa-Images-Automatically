package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.formatPublicDate

const val COVER_RATIO = 1440f / 818f

@Composable
fun PacksScreen(
    viewModel: GalleryViewModel,
    actions: AppActions,
    artistKey: String,
    onBack: () -> Unit,
    onAlbum: ((Collection) -> Unit)? = null,
    onOpen: (Collection) -> Unit,
) {
    val drawing = onAlbum != null
    val saved = if (drawing) viewModel.savedDraws.values.filter { it.artist.key == artistKey } else emptyList()
    val artist = viewModel.artist(artistKey) ?: saved.firstOrNull()?.artist
    val packState = viewModel.packList(artistKey)
    val packs = (packState.packs.orEmpty() + saved.map { it.pack }).distinctBy { it.id }
    val status by viewModel.download.collectAsState()
    // Keyed on packState too: a refresh drops the old list, and this asks for a new one.
    LaunchedEffect(viewModel.artist(artistKey), packState) { viewModel.requestPacks(artistKey) }
    val selected = viewModel.selectedPacks[artistKey].orEmpty()
    val gridState = rememberLazyGridState()
    Scaffold(
        topBar = { AppTopBar(if (drawing) "星光抽卡" else "艺人卡包", onBack = onBack,
            onSaveLocation = if (drawing) null else actions.showSaveLocation) },
        bottomBar = {
            if (!drawing) Column {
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
                ArtistHeader(artist, packState, Modifier.cardEntrance(0, gridState),
                    if (drawing) "共 ${packs.size} 个卡包 · 已抽过 ${saved.size} 包" else null)
            }
            packState.error?.let { error ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NoticeCard(when {
                        saved.isNotEmpty() -> "无法更新卡包列表，正在显示本地卡包。"
                        drawing -> "卡包列表读取失败，请检查网络。"
                        else -> "卡包列表读取失败：$error"
                    }, onRetry = { viewModel.requestPacks(artistKey) }, alert = saved.isEmpty())
                }
            }
            if (packState.packs != null && packs.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NoticeCard("这位艺人暂无公开卡包。", onRetry = null, alert = false)
                }
            }
            if (packState.loading && packs.isEmpty()) {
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
            itemsIndexed(packs, key = { _, pack -> pack.id }) { index, pack ->
                PackCard(pack, !drawing && pack.id in selected, modifier = Modifier.cardEntrance(index + 1, gridState),
                    reveal = index == 0, onOpen = { onOpen(pack) },
                    saved = if (drawing) viewModel.savedDraws[DrawKey(pack)] else null,
                    onAlbum = onAlbum?.let { open -> { open(pack) } },
                    onToggle = { viewModel.togglePack(artistKey, pack.id) })
            }
        }
    }
}

@Composable
private fun ArtistHeader(artist: ArtistRecord, state: PackListState, modifier: Modifier, drawSubtitle: String?) {
    val colors = MaterialTheme.colorScheme
    val packs = state.packs.orEmpty()
    val cover = packs.firstOrNull()?.previewUri ?: artist.avatarUri
    val dark = LocalGalleryDark.current
    val background = if (dark) Color(0xFF292344) else Color(0xFFF2EAFF)
    val glow = if (dark) Color(0xFF573250) else Color(0xFFFFD8EB)
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.horizontalGradient(listOf(background, glow)))) {
        // Keep the names legible even on older Android versions where the blur is a no-op.
        AsyncImage(model = cover, contentDescription = null, modifier = Modifier.matchParentSize().blur(12.dp),
            contentScale = ContentScale.Crop, alpha = 0.5f)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to background, 0.55f to background.copy(alpha = 0.88f), 1f to glow.copy(alpha = 0.3f))))
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 18.dp, end = 10.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ArtistAvatar(artist.name, artist.avatarUri, Modifier.size(76.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(13.dp), tint = colors.primary)
                    Text(if (drawSubtitle == null) "ARTIST" else "STARLIGHT",
                        color = colors.primary, style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                }
                Text(artist.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = colors.onSurface)
                Text(drawSubtitle ?: when {
                    state.packs != null -> "${packs.size} 个卡包 · ${packs.sumOf { it.itemCount }} 张卡片"
                    state.error != null -> "卡包读取失败"
                    else -> "正在读取卡包…"
                }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (drawSubtitle == null) ArtistFavorite(artist)
        }
    }
}

@Composable
private fun PackCard(
    pack: Collection,
    selected: Boolean,
    modifier: Modifier,
    reveal: Boolean,
    onOpen: () -> Unit,
    saved: SavedPack?,
    onAlbum: (() -> Unit)?,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    var coverReady by remember(pack.previewUri) { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val rim = if (selected) Brush.linearGradient(listOf(Palette.Pink, Palette.Lavender, Palette.Pink))
        else Brush.linearGradient(listOf(colors.outlineVariant, colors.primaryContainer, colors.outlineVariant))
    Card(
        onClick = onOpen,
        modifier = modifier.cardPress(source, selected),
        interactionSource = source,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(if (selected) 2.dp else 1.dp, rim),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 4.dp else 1.dp),
    ) {
        Box(Modifier.padding(start = 7.dp, end = 7.dp, top = 7.dp).clip(shape)) {
            AsyncImage(
                model = pack.previewUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { if (reveal) coverReady = true },
                modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO)
                    .background(colors.surfaceVariant).foilSweep(Palette.Lavender, selected, coverReady),
            )
            Box(Modifier.matchParentSize().border(1.dp, Color.White.copy(alpha = 0.28f), shape))
            if (onAlbum == null) CheckCircle(selected, pack.title, onToggle, Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(colors.surface,
            (if (selected) colors.tertiaryContainer else colors.primaryContainer).copy(alpha = 0.38f))))
            .padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(pack.title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            if (onAlbum != null) DrawPackControls(pack, saved, onOpen, onAlbum)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TypeChip("${pack.itemCount} 张")
                Icon(Icons.Default.DateRange, "公开日期", Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                Text(formatPublicDate(pack.publishedAtMs), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}
