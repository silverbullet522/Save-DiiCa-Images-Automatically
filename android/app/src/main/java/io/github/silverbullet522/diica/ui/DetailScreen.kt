package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.KIND_LABELS
import io.github.silverbullet522.diica.data.formatPublicDate
import io.github.silverbullet522.diica.data.orderRarities
import kotlinx.coroutines.flow.distinctUntilChanged

const val CARD_RATIO = 159f / 250f
private const val SMALL_CARD_WIDTH = 159  // smallUri card fronts are 159 px wide
private val GRID_PADDING = 16.dp
private val GRID_GAP = 10.dp
private val TILE_MIN = 110.dp
private val TILE_PADDING = 8.dp

/** The image the grid shows for a card; the preview uses it as its instant placeholder. */
fun gridImageUri(item: Item, tileWidthPx: Int): String? =
    (if (tileWidthPx <= SMALL_CARD_WIDTH * 1.25) item.smallUri else item.mediumUri) ?: item.smallUri ?: item.uri

@Composable
fun DetailScreen(
    viewModel: GalleryViewModel,
    actions: AppActions,
    artistKey: String,
    packId: String,
    onBack: () -> Unit,
    onPreview: (Item) -> Unit,
) {
    val pack = viewModel.pack(artistKey, packId)
    // Restored straight onto this page (or after a refresh), the artist's packs may not be loaded yet.
    LaunchedEffect(viewModel.artists, pack == null) { if (pack == null) viewModel.requestPacks(artistKey) }
    val state = viewModel.detailState(packId)
    val status by viewModel.download.collectAsState()
    val selected = viewModel.selectedItems[packId].orEmpty()
    val filter = viewModel.filters[packId] ?: Filter()
    val visible = viewModel.visibleItems(packId)
    val gridState = rememberLazyGridState()

    LaunchedEffect(pack) {
        if (pack != null && state.header == null && !state.loading && state.error == null) viewModel.requestNextPage(pack)
    }
    // Load the next page as the end of the list comes into view, as the desktop does on scroll.
    LaunchedEffect(gridState, pack) {
        if (pack == null) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && state.header != null && !state.loading && !state.complete && state.error == null) {
                viewModel.requestNextPage(pack)
            }
        }
    }
    LaunchedEffect(state.items.size, state.loading) {
        // A short filtered list may not fill the screen; keep loading until it does.
        val info = gridState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (pack != null && state.header != null && !state.loading && !state.complete && state.error == null &&
            last >= info.totalItemsCount - 6) viewModel.requestNextPage(pack)
    }

    val shown = state.header?.collection ?: pack
    Scaffold(
        topBar = { AppTopBar(shown?.title ?: "卡包详情", onBack = onBack, onSaveLocation = actions.showSaveLocation) },
        bottomBar = {
            Column {
                DownloadPanel(status, viewModel::cancelDownload, viewModel::dismissDownload)
                if (pack != null) {
                    val cards = state.items.filter { it.id in selected }
                    SelectionBar(
                        text = "已选 ${selected.size} 张卡片",
                        highlighted = selected.isNotEmpty(),
                        selectedLabel = "下载选中",
                        selectedEnabled = cards.isNotEmpty() && !status.running,
                        onSelected = { actions.download { viewModel.downloadItems(pack, cards) } },
                        allLabel = "全部下载",
                        allEnabled = !status.running,
                        onAll = { actions.download { viewModel.downloadPacks(listOf(pack)) } },
                    )
                }
            }
        },
    ) { padding ->
        if (pack == null || shown == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                val packState = viewModel.packList(artistKey)
                val error = packState.error
                when {
                    viewModel.catalogLoading || packState.loading -> CircularProgressIndicator()
                    error != null -> NoticeCard("卡包列表读取失败：$error",
                        onRetry = { viewModel.requestPacks(artistKey) }, modifier = Modifier.padding(16.dp))
                    else -> Text("找不到这个卡包。")
                }
            }
            return@Scaffold
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val columns = maxOf(1, ((maxWidth - GRID_PADDING * 2 + GRID_GAP) / (TILE_MIN + GRID_GAP)).toInt())
            val tileWidth: Dp = (maxWidth - GRID_PADDING * 2 - GRID_GAP * (columns - 1)) / columns
            val tilePx = with(LocalDensity.current) { tileWidth.roundToPx() }
            val compact = tileWidth < 134.dp * LocalDensity.current.fontScale
            val titleLines = rememberTitleLines(state.items, tileWidth - TILE_PADDING * 2)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
                verticalArrangement = Arrangement.spacedBy(GRID_GAP),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PackHeader(pack, shown, state)
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CardsHeader(shown.itemCount, state, visible.size, filter,
                        onFilter = { viewModel.filters[packId] = it })
                }
                items(visible, key = { it.id }) { item ->
                    CardTile(item, item.id in selected, gridImageUri(item, tilePx), titleLines, compact,
                        onOpen = { onPreview(item) }, onToggle = { viewModel.toggleItem(packId, item.id) })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ListFooter(state, empty = filter.active && visible.isEmpty() && state.complete,
                        onRetry = { viewModel.requestNextPage(pack) })
                }
            }
        }
    }
}

/** Title lines shared by every tile (1 or 2), so rows line up as on the desktop. */
@Composable
private fun rememberTitleLines(items: List<Item>, width: Dp): Int {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val widthPx = with(LocalDensity.current) { width.roundToPx() }.coerceAtLeast(1)
    return remember(items.size, widthPx, style) {
        items.maxOfOrNull {
            measurer.measure(it.title, style, maxLines = 2, constraints = Constraints(maxWidth = widthPx)).lineCount
        }?.coerceIn(1, 2) ?: 2
    }
}

@Composable
private fun PackHeader(pack: Collection, shown: Collection, state: DetailState) {
    Surface(shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cover: @Composable (Modifier) -> Unit = { modifier ->
                AsyncImage(
                    model = pack.previewUri ?: state.header?.coverUri, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = modifier.aspectRatio(COVER_RATIO).background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
            if (maxWidth >= 620.dp) {
                val coverWidth = minOf(520.dp, maxWidth * 0.45f)
                Row {
                    cover(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp)
                        .width(coverWidth).clip(RoundedCornerShape(14.dp)))
                    PackDescription(shown, state)
                }
            } else {
                Column {
                    cover(Modifier.fillMaxWidth())
                    PackDescription(shown, state)
                }
            }
        }
    }
}

@Composable
private fun PackDescription(shown: Collection, state: DetailState) {
    Column(Modifier.padding(16.dp)) {
        Text(shown.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Fact("公开日期", formatPublicDate(shown.publishedAtMs))
            Fact("卡片", "${shown.itemCount} 张")
        }
        HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text("介绍", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val header = state.header
        when {
            header == null -> Text("正在读取卡包…", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            header.description.isBlank() -> Text("暂无描述", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> ExpandableText(header.description)
        }
    }
}

@Composable
private fun Fact(name: String, value: String) {
    Column {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ExpandableText(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflowing by remember { mutableStateOf(false) }
    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow })
    if (overflowing || expanded) {
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (expanded) "收起" else "展开")
        }
    }
}

@Composable
private fun CardsHeader(itemCount: Int, state: DetailState, visibleCount: Int, filter: Filter, onFilter: (Filter) -> Unit) {
    Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text("卡片", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            val loaded = "已加载 ${state.items.size} / $itemCount 张"
            Text(if (filter.active) "显示 $visibleCount 张 · $loaded" else loaded,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val kinds = KIND_LABELS.keys.filter { kind -> state.items.any { it.kind == kind } }
        val rarities = orderRarities(state.items.map { it.rarity })
        if (kinds.isNotEmpty()) {
            FilterRow("类型", listOf<String?>(null) + kinds, filter.kind, { KIND_LABELS[it] ?: it }) {
                onFilter(filter.copy(kind = it))
            }
        }
        if (rarities.size > 1) {
            FilterRow("稀有度", listOf<String?>(null) + rarities, filter.rarity, { it }) {
                onFilter(filter.copy(rarity = it))
            }
        }
    }
}

@Composable
private fun FilterRow(
    name: String,
    options: List<String?>,
    current: String?,
    label: (String) -> String,
    onSelect: (String?) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 44.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                FilterChip(
                    selected = option == current,
                    onClick = { onSelect(option) },
                    shape = CircleShape,
                    border = if (option == current) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    label = { Text(if (option == null) "全部" else label(option)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CardTile(
    item: Item,
    selected: Boolean,
    imageUri: String?,
    titleLines: Int,
    compact: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (selected) BorderStroke(2.dp, Palette.Pink) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(TILE_PADDING)) {
            Box {
                AsyncImage(
                    // An explicit cache key lets the preview reuse this bitmap as its placeholder.
                    model = remember(imageUri) {
                        ImageRequest.Builder(context).data(imageUri).memoryCacheKey(imageUri).build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(CARD_RATIO)
                        .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                )
                CheckCircle(selected, item.title, onToggle, Modifier.align(Alignment.TopEnd))
            }
            Text(item.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium,
                minLines = titleLines, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.rarity ?: "", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                KIND_LABELS[item.kind]?.let { label ->
                    val icon = Modifier.size(18.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(2.dp)
                    val tint = MaterialTheme.colorScheme.onPrimaryContainer
                    when {
                        !compact -> TypeChip(label)
                        item.kind == "audio" -> Icon(painterResource(R.drawable.ic_audio), label, icon, tint)
                        else -> Icon(Icons.Default.PlayArrow, label, icon, tint)
                    }
                }
            }
        }
    }
}

@Composable
private fun ListFooter(state: DetailState, empty: Boolean, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            state.error != null -> NoticeCard("卡片列表加载失败：${state.error}", onRetry = onRetry)
            state.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("继续读取卡片…", style = MaterialTheme.typography.bodySmall, color = muted)
            }
            empty -> Text("没有符合条件的卡片", style = MaterialTheme.typography.bodyMedium, color = muted)
            state.complete -> Text("已显示全部公开卡片", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
