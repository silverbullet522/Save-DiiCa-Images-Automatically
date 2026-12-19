package io.github.silverbullet522.diica.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class DrawTab(val title: String) { Pool("星光抽卡"), Album("抽卡图鉴"), History("抽卡记录") }

@Composable
internal fun DrawTabs(tab: DrawTab, modifier: Modifier, onSelect: (DrawTab) -> Unit) {
    BoxWithConstraints(modifier) {
        val cramped = maxWidth < 245.dp
        Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(15.dp))
            .background(Glass).border(1.dp, Frost, RoundedCornerShape(15.dp)).padding(3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            DrawTab.entries.forEach { entry ->
                val selected = tab == entry
                Row(Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Color(0xFF64469D) else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { onSelect(entry) },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (!cramped && selected) Icon(painterResource(R.drawable.ic_glint), null,
                        Modifier.padding(end = 3.dp).size(11.dp), tint = Gold)
                    Text(entry.title, color = if (selected) Color.White else Palette.NightText,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (cramped) 12.sp else 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun ArchiveSummary(pack: Collection, total: Long, found: Int, size: Int, history: Boolean) {
    val ratio = (found.toFloat() / size.coerceAtLeast(1)).coerceIn(0f, 1f)
    val complete = size > 0 && found == size
    val motion = LocalGalleryMotion.current
    val progress = remember { Animatable(if (motion) 0f else ratio) }
    LaunchedEffect(ratio, motion) {
        if (motion) progress.animateTo(ratio, tween(480)) else progress.snapTo(ratio)
    }
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(Glass)
        .border(1.dp, if (complete) Gold else Frost, PanelShape)
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(91.dp).aspectRatio(COVER_RATIO).clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.draw_limited), null)
                AsyncImage(model = pack.previewUri, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(pack.artist, color = Gold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(pack.title, color = Color.White, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (history) "本地记录 · 累计 $total 抽" else "累计 $total 抽", color = Palette.NightText,
                style = MaterialTheme.typography.labelLarge)
            Text(if (complete) "✦ 全套集齐  $found / $size" else "集齐 $found / $size", color = if (complete) Gold else Palette.Mint,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Frost)) {
            Box(Modifier.fillMaxWidth(progress.value).height(6.dp).clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(Palette.Lavender, Palette.Pink, Gold))))
        }
    }
}

@Composable
internal fun DrawAlbum(pack: Collection, pool: DrawPool, session: DrawSession, onPreview: (List<Item>, Int) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(AlbumFilter.All) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val counts = session.counts
    val owned = remember(pool, counts) { AlbumFilter.Collected.apply(pool.cards, counts) }
    val positions = remember(owned) { owned.withIndex().associate { it.value.id to it.index } }
    val visible = remember(pool, counts, filter) { filter.apply(pool.cards, counts) }
    LazyVerticalGrid(columns = GridCells.Adaptive(99.dp), state = grid, modifier = Modifier.widthIn(max = 990.dp)
        .fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 20.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ArchiveSummary(pack, session.total, owned.size, pool.size, history = false)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                AlbumFilter.entries.forEach { option ->
                    val number = when (option) {
                        AlbumFilter.All -> pool.size
                        AlbumFilter.Collected -> owned.size
                        AlbumFilter.Missing -> pool.size - owned.size
                    }
                    val selected = option == filter
                    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                        .selectable(selected, role = Role.Tab) { filter = option; scope.launch { grid.scrollToItem(0) } }
                        .padding(vertical = 5.dp).background(if (selected) Palette.Lavender else Glass, CircleShape)
                        .padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                        Text("${option.label}  $number", color = if (selected) Palette.Ink else Palette.NightText,
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            ArchiveMessage(if (owned.isEmpty()) "还没抽到卡片，去星光抽卡试试吧" else "这个卡包已全部集齐！")
        }
        itemsIndexed(visible, key = { _, item -> item.id }) { index, item ->
            val slot = positions[item.id]
            val source = remember { MutableInteractionSource() }
            val tier = rarityStyle(item.rarity) ?: RarityStyle.Normal
            val shape = RoundedCornerShape(15.dp)
            val copies = counts[item.id] ?: 0
            val action = if (slot != null) Modifier.cardPress(source).clickable(interactionSource = source,
                indication = null, role = Role.Button, onClickLabel = "查看大图") { onPreview(owned, slot) } else Modifier
            val placement = if (LocalGalleryMotion.current) Modifier.animateItem(fadeInSpec = null) else Modifier
            Column(placement.cardEntrance(index, grid).then(action).clip(shape)
                .background(Brush.verticalGradient(listOf(Glass, tier.light.copy(alpha = if (copies > 0) 0.23f else 0.11f))))
                .border(1.dp, tier.light.copy(alpha = if (copies > 0) 0.6f else 0.23f), shape).padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AlbumArt(item, tier, copies > 0, Modifier.fillMaxWidth())
                Text(item.title, color = if (copies > 0) Color.White else Palette.NightText, maxLines = 2, minLines = 2,
                    style = MaterialTheme.typography.labelMedium, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (tier == RarityStyle.Limited) "LIM" else tier.code, color = tier.light,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text(if (copies > 0) "×$copies" else "未收集", color = if (copies > 0) Gold else Palette.NightText,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun AlbumArt(item: Item, tier: RarityStyle, owned: Boolean, modifier: Modifier) {
    Box(modifier.aspectRatio(CARD_RATIO).clip(RoundedCornerShape(if (owned) 8.dp else 6.dp))) {
        Image(painterResource(tier.cardBack), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        if (owned) AsyncImage(model = item.mediumUri ?: item.smallUri ?: item.uri, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss")

@Composable
internal fun DrawHistory(
    pack: Collection, pool: DrawPool?, session: DrawSession, viewModel: GalleryViewModel,
    onPreview: (List<Item>, Int) -> Unit,
) {
    val key = DrawKey(pack)
    val total = session.total
    val rows = remember(key, total) { mutableStateListOf<DrawBatch>() }
    var request by remember(key, total) { mutableIntStateOf(0) }
    var loading by remember(key, total) { mutableStateOf(true) }
    var failed by remember(key, total) { mutableStateOf(false) }
    var more by remember(key, total) { mutableStateOf(true) }
    val indexed = remember(pool) { pool?.cards?.associateBy { it.id }.orEmpty() }
    val found = if (pool == null) session.collected.size else session.collected.count { it in indexed }
    LaunchedEffect(key, total, request) {
        loading = true
        failed = false
        try {
            val page = viewModel.drawHistory(key, rows.lastOrNull()?.id ?: Long.MAX_VALUE)
            rows.addAll(page)
            more = page.size == DrawStore.PAGE_SIZE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxSize(), contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item { ArchiveSummary(pack, total, found, pool?.size ?: pack.itemCount, history = true) }
        items(rows, key = { it.id }) { batch ->
            val cards = batch.cards
            val available = cards.mapNotNull { indexed[it.item.id] }
            val instant = Instant.ofEpochMilli(batch.time).atZone(ZoneId.systemDefault()).format(stamp)
            Column(Modifier.fillMaxWidth().clip(PanelShape).background(Glass).border(1.dp, Frost, PanelShape)
                .padding(horizontal = 13.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(15.dp), tint = Gold)
                    Text(if (cards.size == 1) "单抽" else "十连抽", color = Color.White,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(instant, Modifier.weight(1f), textAlign = TextAlign.End,
                        color = Palette.NightText, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Frost))
                cards.forEachIndexed { index, entry ->
                    val art = indexed[entry.item.id]
                    val tier = rarityStyle(entry.item.rarity) ?: RarityStyle.Normal
                    val action = if (art == null) Modifier else Modifier
                        .clickable(role = Role.Button, onClickLabel = "查看大图") {
                            onPreview(available, cards.take(index).count { it.item.id in indexed })
                        }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).then(action),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((index + 1).toString().padStart(2, '0'), color = Palette.Lavender,
                            style = MaterialTheme.typography.labelSmall)
                        AlbumArt(art ?: entry.item, tier, art != null, Modifier.width(26.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.item.title, color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Text(tier.code, color = tier.light, style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold)
                        }
                        Text(if (entry.copy == 1) "NEW" else "第 ${entry.copy} 张",
                            Modifier.background(if (entry.copy == 1) Gold else Frost, CircleShape)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            color = if (entry.copy == 1) Palette.Ink else Palette.NightText,
                            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp), color = Gold)
                    failed || more -> TextButton(onClick = { request++ }) {
                        Text(if (failed) "读取失败，点击重试" else "加载更早的记录", color = Gold)
                    }
                    rows.isEmpty() -> ArchiveMessage("这个卡包还没有抽卡记录")
                    else -> Text("已显示全部记录", color = Palette.NightText, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ArchiveMessage(message: String) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Image(painterResource(R.drawable.draw_sealed), null, Modifier.width(72.dp).aspectRatio(CARD_RATIO))
        Text(message, color = Palette.NightText, textAlign = TextAlign.Center)
    }
}
