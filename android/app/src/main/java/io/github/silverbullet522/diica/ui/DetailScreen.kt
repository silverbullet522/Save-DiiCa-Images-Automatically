package io.github.silverbullet522.diica.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import java.text.Normalizer
import kotlinx.coroutines.flow.distinctUntilChanged

const val CARD_RATIO = 159f / 250f
private const val SMALL_CARD_WIDTH = 159  // smallUri card fronts are 159 px wide
private val GRID_PADDING = 16.dp
private val GRID_GAP = 10.dp
private val TILE_MIN = 110.dp
private val TILE_PADDING = 8.dp

/** Exact labels only. Keep the server's name as the filter key and accessibility label. */
internal enum class RarityStyle(val code: String, val ink: Color, val light: Color) {
    Limited("Limited", Color(0xFFA12660), Color(0xFFFFA2CF)),
    Ultra("UR", Color(0xFF855000), Color(0xFFFFD478)),
    Super("SR", Color(0xFF6130B0), Color(0xFFCAB0FF)),
    Rare("R", Color(0xFF11665C), Color(0xFF8DE7CD)),
    Normal("N", Color(0xFF415975), Color(0xFFB1CBEA)),
}

internal fun rarityStyle(name: String?): RarityStyle? = when (
    name?.let { Normalizer.normalize(it, Normalizer.Form.NFKC).trim().lowercase() }
) {
    "リミテッド", "limited", "l", "lim", "lr" -> RarityStyle.Limited
    "ウルトラレア", "ultra rare", "ur" -> RarityStyle.Ultra
    "スーパーレア", "super rare", "sr", "ssr" -> RarityStyle.Super
    "レア", "rare", "r" -> RarityStyle.Rare
    "ノーマル", "normal", "n" -> RarityStyle.Normal
    else -> null
}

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
    onDraw: () -> Unit,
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
                    PackHeader(pack, shown, state, onDraw, Modifier.cardEntrance(0, gridState))
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CardsHeader(shown.itemCount, state, visible.size, filter,
                        onFilter = { viewModel.filters[packId] = it })
                }
                itemsIndexed(visible, key = { _, item -> item.id }) { index, item ->
                    val placement = if (LocalGalleryMotion.current) {
                        Modifier.animateItem(fadeInSpec = null, placementSpec = tween(230), fadeOutSpec = null)
                    } else Modifier
                    CardTile(item, item.id in selected, gridImageUri(item, tilePx), titleLines, compact,
                        modifier = placement.cardEntrance(index + 1, gridState),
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
private fun PackHeader(pack: Collection, shown: Collection, state: DetailState, onDraw: () -> Unit, modifier: Modifier) {
    val image = pack.previewUri ?: state.header?.coverUri
    var ready by remember(image) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier, shape = RoundedCornerShape(22.dp), shadowElevation = 1.dp,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cover: @Composable (Modifier) -> Unit = { art ->
                val shape = RoundedCornerShape(16.dp)
                AsyncImage(
                    model = image, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { ready = true },
                    modifier = art.aspectRatio(COVER_RATIO).clip(shape).background(colors.surfaceVariant)
                        .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
                        .foilSweep(Palette.Lavender, reveal = ready),
                )
            }
            if (maxWidth >= 620.dp) {
                val coverWidth = minOf(520.dp, maxWidth * 0.45f)
                Row {
                    cover(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp)
                        .width(coverWidth))
                    PackDescription(shown, state, onDraw)
                }
            } else {
                Column {
                    cover(Modifier.padding(start = 7.dp, top = 7.dp, end = 7.dp).fillMaxWidth())
                    PackDescription(shown, state, onDraw)
                }
            }
        }
    }
}

@Composable
private fun PackDescription(shown: Collection, state: DetailState, onDraw: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(
        listOf(colors.surface, colors.primaryContainer.copy(alpha = 0.32f),
            colors.tertiaryContainer.copy(alpha = 0.15f)))).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(14.dp), tint = colors.primary)
            Text(shown.artist, color = colors.primary, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(shown.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.DateRange, "公开日期", Modifier.size(16.dp), tint = colors.primary)
                Text(formatPublicDate(shown.publishedAtMs), style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(R.drawable.ic_gallery_grid), "卡片", Modifier.size(16.dp), tint = colors.primary)
                Text("${shown.itemCount} 张", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        DrawEntry(onDraw, Modifier.fillMaxWidth())
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            drawLine(colors.outline.copy(alpha = 0.42f), Offset(0f, center.y), Offset(size.width, center.y),
                strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
        }
        Text("卡包介绍", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(18.dp), tint = colors.primary)
            Spacer(Modifier.width(6.dp))
            Text("卡片", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            val loaded = "已加载 ${state.items.size} / $itemCount 张"
            Text(if (filter.active) "显示 $visibleCount 张 · $loaded" else loaded,
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (filter.active) {
                TextButton(onClick = { onFilter(Filter()) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("重置")
                }
            }
        }
        val kinds = KIND_LABELS.keys.filter { kind -> state.items.any { it.kind == kind } }
        val rarities = orderRarities(state.items.map { it.rarity })
        if (kinds.isNotEmpty() || rarities.size > 1) {
            Surface(shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    if (kinds.isNotEmpty()) {
                        FilterRow("类型", kinds, filter.kind, { KIND_LABELS[it] ?: it }) {
                            onFilter(filter.copy(kind = it))
                        }
                    }
                    if (rarities.size > 1) {
                        // If a pack lists the same tier in multiple languages, keep the options distinguishable.
                        val counts = rarities.groupingBy { rarityStyle(it) }.eachCount()
                        FilterRow("稀有度", rarities, filter.rarity, { name ->
                            rarityStyle(name)?.takeIf { counts[it] == 1 }?.code ?: name
                        }) {
                            onFilter(filter.copy(rarity = it))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    name: String,
    options: List<String>,
    current: String?,
    label: (String) -> String,
    onSelect: (String?) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 44.dp))
        val scroll = rememberScrollState()
        val colors = MaterialTheme.colorScheme
        val dark = LocalGalleryDark.current
        LaunchedEffect(current) { if (current == null) scroll.scrollTo(0) }
        Row(Modifier.weight(1f).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (option in listOf<String?>(null) + options) {
                val tier = rarityStyle(option)
                val text = option?.let(label) ?: "全部"
                FilterChip(
                    selected = option == current,
                    onClick = { onSelect(option) },
                    shape = RoundedCornerShape(11.dp),
                    border = null,
                    label = {
                        Text(text, Modifier.clearAndSetSemantics {
                            contentDescription = name + (if (tier != null) option else text)
                        }, fontWeight = FontWeight.Bold)
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = tier?.light?.copy(alpha = if (dark) 0.14f else 0.24f) ?: colors.surfaceContainerHigh,
                        labelColor = (if (dark) tier?.light else tier?.ink) ?: colors.onSurfaceVariant,
                        selectedContainerColor = colors.primary,
                        selectedLabelColor = colors.onPrimary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun RarityBadge(name: String, selected: Boolean) {
    val tier = rarityStyle(name)
    if (tier == null) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val dark = LocalGalleryDark.current
    val ink = if (dark) tier.light else tier.ink
    val wash = Brush.horizontalGradient(listOf(
        tier.light.copy(alpha = if (dark) 0.22f else 0.40f),
        tier.light.copy(alpha = if (dark) 0.10f else 0.17f),
    ))
    val shape = RoundedCornerShape(7.dp)
    val glint = if (LocalGalleryMotion.current) {
        val spin = animateFloatAsState(if (selected) 1f else 0f, tween(360), label = "Rarity glint")
        Modifier.graphicsLayer {
            val angle = spin.value
            rotationZ = 90f * angle
            scaleX = 1f + 1.6f * angle * (1f - angle)
            scaleY = scaleX
        }
    } else Modifier
    Row(Modifier.clip(shape).background(wash).border(1.dp, ink.copy(alpha = if (selected) 0.54f else 0.15f), shape)
        .clearAndSetSemantics { contentDescription = "稀有度 $name" }
        .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_glint), null, glint.size(11.dp), tint = ink)
        Text(tier.code, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold,
            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CardTile(
    item: Item,
    selected: Boolean,
    imageUri: String?,
    titleLines: Int,
    compact: Boolean,
    modifier: Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val accent = rarityStyle(item.rarity)?.light ?: Palette.Lavender
    val outline = if (selected) {
        BorderStroke(2.dp, Brush.linearGradient(listOf(Palette.Pink, accent, Palette.Pink)))
    } else BorderStroke(1.dp, colors.outlineVariant)
    Card(
        onClick = onOpen,
        modifier = modifier.cardPress(source, selected),
        interactionSource = source,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = outline,
    ) {
        Column(Modifier.background(Brush.verticalGradient(
            listOf(colors.surface, accent.copy(alpha = if (selected) 0.19f else 0.055f))))
            .padding(TILE_PADDING)) {
            Box {
                AsyncImage(
                    // An explicit cache key lets the preview reuse this bitmap as its placeholder.
                    model = remember(imageUri) {
                        ImageRequest.Builder(context).data(imageUri).memoryCacheKey(imageUri).build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(CARD_RATIO)
                        .clip(RoundedCornerShape(10.dp)).background(colors.surfaceVariant)
                        .foilSweep(accent, selected),
                )
                CheckCircle(selected, item.title, onToggle, Modifier.align(Alignment.TopEnd))
            }
            Text(item.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium,
                minLines = titleLines, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 7.dp).heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.weight(1f)) {
                    item.rarity?.let { RarityBadge(it, selected) }
                }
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
