package io.github.silverbullet522.diica.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import kotlinx.coroutines.CancellationException
import kotlin.random.Random

internal val Gold = Color(0xFFFFDA8B)
internal val Glass = Color(0xBF221F40)
internal val Frost = Color(0x35E9DEFF)
internal val PanelShape = RoundedCornerShape(20.dp)

@Composable
internal fun DrawEntry(onDraw: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 48.dp).cardPress(source).clip(RoundedCornerShape(14.dp))
        .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onDraw)
        .background(Brush.linearGradient(listOf(Color(0xFF38237B), Color(0xFF6842D9), Color(0xFFA53985))))
        .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(15.dp), tint = Gold)
        Spacer(Modifier.width(5.dp))
        Text("星光抽卡", fontWeight = FontWeight.Bold, color = Color.White, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun CardFan(modifier: Modifier) {
    Box(modifier.aspectRatio(CARD_RATIO)) {
        listOf(R.drawable.draw_r, R.drawable.draw_ur, R.drawable.draw_sealed).forEachIndexed { index, resource ->
            val side = when (index) { 0 -> -1; 1 -> 1; else -> 0 }
            Image(painterResource(resource), null, Modifier.fillMaxSize()
                .offset(x = 10.dp * side, y = if (side == 0) (-2).dp else 1.dp).rotate(side * 19f))
        }
    }
}

@Composable
internal fun DrawScreen(
    viewModel: GalleryViewModel, artistKey: String, packId: String, initialTab: DrawTab, onClose: () -> Unit,
) {
    val ledger = remember(artistKey, packId) { DrawKey(artistKey.substringBefore(':'), packId) }
    val remote = viewModel.pack(artistKey, packId)
    val saved = viewModel.savedDraws[ledger]
    val artist = viewModel.artist(artistKey) ?: saved?.artist
    val pack = remote ?: saved?.pack
    val artistPacks = viewModel.packList(artistKey)
    val detail = viewModel.drawDetail(ledger)
    val session = viewModel.drawSession(ledger)
    var pool by remember(ledger) { mutableStateOf<DrawPool?>(session.cachedPool) }
    var retry by remember { mutableIntStateOf(0) }
    var cacheFailed by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel.artists, artistPacks, remote == null) {
        if (remote == null) viewModel.requestPacks(artistKey)
    }
    // A completed earlier pool is immediately useful in airplane mode. Replace it only
    // after the entire live catalogue has arrived, independent of any gallery filters.
    LaunchedEffect(ledger, remote, viewModel.readingDraws, retry) {
        if (viewModel.readingDraws) return@LaunchedEffect
        cacheFailed = false
        if (pool == null && saved != null) {
            try {
                pool = viewModel.savedPool(ledger)
                cacheFailed = pool == null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cacheFailed = true
            }
        }
        if (remote != null) viewModel.prepareDraw(remote)?.let { pool = it }
    }

    val motion = LocalGalleryMotion.current
    val prefs = LocalGalleryPreferences.current
    val audio = rememberDrawAudio()
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var batch by rememberSaveable { mutableLongStateOf(0L) }
    var awaiting by rememberSaveable { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var preview by remember { mutableIntStateOf(-1) }
    var previewCards by remember { mutableStateOf(emptyList<Item>()) }
    val current = pool
    val shown = detail.header?.collection ?: pack
    val hasResult = batch > 0 && batch == session.total && session.results.isNotEmpty()
    val completed = session.added > 0 && current != null && current.cards.all { it.id in session.collected }
    val reveal = remember(batch) { Animatable(if (playing) 0f else 1f) }
    val progress = remember(reveal, playing, motion) { { if (playing && motion) reveal.value else 1f } }

    LaunchedEffect(awaiting, session.total, session.saving) {
        if (awaiting > 0 && session.total == awaiting && session.results.isNotEmpty()) {
            awaiting = 0
            batch = session.total
            playing = tab == DrawTab.Pool
        } else if (!session.saving) {
            // After process recreation the ledger is authoritative. Never replay a pending pull.
            awaiting = 0
        }
    }
    LaunchedEffect(batch, motion, playing) {
        if (!playing) return@LaunchedEffect
        val cards = session.results
        if (motion) {
            if (prefs.soundOn) audio.play("deal")
            var heard = 0
            reveal.animateTo(1f, tween(if (cards.size == 1) 1800 else 3100, easing = LinearEasing)) {
                val visible = revealedCount(cards, value)
                if (visible > heard && prefs.soundOn) audio.play(soundName(cards[visible - 1]))
                heard = visible
            }
        } else if (!completed && prefs.soundOn) {
            val best = cards.minBy { (rarityStyle(it.rarity) ?: RarityStyle.Normal).ordinal }
            audio.play(soundName(best))
        }
        if (completed && prefs.soundOn) audio.play("complete")
        playing = false
    }

    fun skip() {
        if (playing && completed && prefs.soundOn) audio.play("complete")
        playing = false
    }

    fun back() {
        when {
            preview >= 0 -> preview = -1
            playing -> skip()
            tab != DrawTab.Pool && tab != initialTab -> tab = DrawTab.Pool
            tab == DrawTab.Pool && hasResult -> batch = 0
            else -> onClose()
        }
    }
    fun openPreview(cards: List<Item>, index: Int) {
        previewCards = cards
        preview = index
    }
    fun draw(count: Int) {
        if (session.saving || (awaiting != 0L && !session.saveFailed) ||
            current == null || artist == null || shown == null) return
        awaiting = session.total + count
        viewModel.saveDraw(artist, shown.copy(previewUri = shown.previewUri ?: detail.header?.coverUri), current, count)
    }

    BackHandler(enabled = preview >= 0 || hasResult || tab != initialTab) { back() }
    LightSystemBars()
    val error = when {
        detail.error != null -> detail.error
        cacheFailed -> "本地卡池暂不可用"
        remote != null -> null
        artistPacks.error != null -> artistPacks.error
        viewModel.catalogLoading || artistPacks.loading || viewModel.readingDraws -> null
        artist == null || artistPacks.packs != null -> "找不到这个卡包"
        else -> null
    }
    val celebration = if (playing && hasResult && motion) Modifier.celebrateDraw(session.results, progress) else Modifier
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().starStage().then(celebration).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White) }
                DrawTabs(tab, Modifier.weight(1f)) { target ->
                    if (target != tab) {
                        playing = false
                        tab = target
                    }
                }
                DrawSoundToggle(tint = Gold)
            }
            val footer: @Composable () -> Unit = {
                if (current != null && current.size > 0 && shown != null) {
                    when {
                        session.saving || (awaiting != 0L && !session.saveFailed) ->
                            CircularProgressIndicator(Modifier.padding(16.dp).size(24.dp), color = Gold)
                        session.saveFailed -> {
                            Text("未能保存，本次未计入进度。请检查可用空间。", color = Palette.NightText,
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { session.pending?.let { draw(it.size) } }) { Text("重试保存", color = Gold) }
                        }
                        else -> DrawActions(hasResult, playing, onSkip = ::skip, onDraw = ::draw)
                    }
                }
                Text("仅本地模拟，非官方概率，不获得实体或账号卡片",
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 9.dp),
                    color = Palette.NightText, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            }
            if (current != null && (remote == null || detail.error != null)) {
                Text("正在使用已保存的卡池", Modifier.padding(top = 6.dp), color = Palette.NightText,
                    style = MaterialTheme.typography.labelSmall)
            }
            when {
                viewModel.drawReadError -> ArchiveNotice("无法读取抽卡存档，已暂停写入", viewModel::reloadDraws)
                viewModel.readingDraws -> ArchiveNotice("正在读取本地进度…")
                tab == DrawTab.History && shown != null -> DrawHistory(shown, current, session, viewModel, ::openPreview)
                current == null || current.size == 0 || shown == null -> {
                    val empty = current != null && current.size == 0
                    when {
                        empty -> ArchiveNotice("此卡包暂无可抽取的卡片")
                        error != null -> ArchiveNotice("卡池读取失败 · $error") {
                            when {
                                remote != null -> retry++
                                viewModel.artist(artistKey) == null || artistPacks.packs != null -> viewModel.refreshCatalog()
                                else -> viewModel.requestPacks(artistKey)
                            }
                        }
                        else -> ArchiveNotice("正在整理完整卡池 · 已读取 ${detail.items.size} 张")
                    }
                }
                tab == DrawTab.Album -> DrawAlbum(shown, current, session, ::openPreview)
                else -> key(batch) {
                    DrawStage(shown, shown.previewUri ?: detail.header?.coverUri, current, session, hasResult, playing,
                        progress, onOpen = { openPreview(session.results, it) }, onOdds = { batch = 0L }, footer)
                }
            }
        }
        if (preview in previewCards.indices) {
            PreviewScreen(viewModel, artistKey, packId, previewCards[preview].id,
                drawn = previewCards, drawIndex = preview, onBack = { preview = -1 })
        }
    }
}

@Composable
private fun ArchiveNotice(text: String, onRetry: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(painterResource(R.drawable.draw_sealed), null, Modifier.width(92.dp).aspectRatio(CARD_RATIO))
            Text(text, textAlign = TextAlign.Center, color = Palette.NightText)
            if (onRetry != null) TextButton(onClick = onRetry) { Text("重试", color = Gold) }
        }
    }
}

/** Starlight stays static between pulls. The gradients and star field are reused until resize. */
internal fun Modifier.starStage(ticket: Boolean = false) = drawWithCache {
    val backdrop = Brush.verticalGradient(listOf(Color(0xFF1A1335), Color(0xFF31205C), Palette.Night))
    val light = Brush.radialGradient(listOf(Color(0x806E51D9), Color.Transparent),
        center = Offset(size.width * 0.3f, size.height * 0.4f), radius = size.maxDimension * 0.6f)
    val pink = Brush.radialGradient(listOf(Color(0x66CE3A97), Color.Transparent),
        center = Offset(size.width, size.height * 0.25f), radius = size.maxDimension * 0.46f)
    val random = Random(123)
    val stars = List(90) { Offset(random.nextFloat() * size.width, random.nextFloat() * size.height) }
    onDrawBehind {
        drawRect(backdrop)
        drawRect(light)
        drawRect(pink)
        stars.forEachIndexed { index, at ->
            if (ticket && at.x < size.width * 0.51f && at.y in size.height * 0.13f..size.height * 0.85f)
                return@forEachIndexed
            val r = if (index % 11 == 0) 1.4.dp.toPx() else 0.74.dp.toPx()
            drawCircle(if (index % 7 == 0) Gold else Palette.Lavender, r, at, alpha = 0.48f)
            if (index % 11 == 0) {
                drawLine(Color.White, at - Offset(0f, 3 * r), at + Offset(0f, 3 * r), 0.6.dp.toPx())
                drawLine(Color.White, at - Offset(2 * r, 0f), at + Offset(2 * r, 0f), 0.6.dp.toPx())
            }
        }
    }
}

@Composable
private fun DrawStage(
    pack: Collection, cover: String?, pool: DrawPool, session: DrawSession, result: Boolean, playing: Boolean,
    progress: () -> Float, onOpen: (Int) -> Unit, onOdds: () -> Unit, footer: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.widthIn(max = 980.dp).fillMaxSize(), contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 580.dp && maxWidth > maxHeight * 1.25f
        val tall = maxHeight > 555.dp
        val height = maxHeight
        if (wide) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.12f).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    if (result) DrawGrid(session, playing, progress, onOpen, height, tall = false)
                    else Odds(pool)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (result) {
                        ResultTitle(session, pool, playing, progress)
                        DrawMeta(session, pool, playing, onOdds)
                    } else PoolInfo(pack, cover, pool, session, compact = true)
                    footer()
                }
            }
        } else {
            Column(Modifier.widthIn(max = 545.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (result) {
                            ResultTitle(session, pool, playing, progress)
                            Spacer(Modifier.height(if (tall) 24.dp else 13.dp))
                            DrawGrid(session, playing, progress, onOpen, height - 272.dp, tall)
                            DrawMeta(session, pool, playing, onOdds)
                        } else {
                            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                PoolInfo(pack, cover, pool, session, compact = false)
                                Odds(pool)
                            }
                        }
                    }
                }
                footer()
            }
        }
    }
}

@Composable
private fun PoolInfo(pack: Collection, cover: String?, pool: DrawPool, session: DrawSession, compact: Boolean) {
    val hero: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.aspectRatio(COVER_RATIO).clip(RoundedCornerShape(15.dp)).background(Palette.NightButton),
            contentAlignment = Alignment.Center) {
            CardFan(Modifier.width(if (compact) 32.dp else 75.dp))
            AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        }
    }
    val title: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(pack.artist, color = Gold, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(pack.title, color = Color.White,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
        }
    }
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(Glass).border(1.dp, Frost, PanelShape)) {
        if (compact) {
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                hero(Modifier.fillMaxWidth(0.42f))
                title(Modifier.weight(1f))
            }
        } else {
            hero(Modifier.padding(6.dp).fillMaxWidth())
            title(Modifier.padding(start = 14.dp, end = 14.dp, top = 5.dp))
        }
        DrawStats(session, pool, Modifier.padding(start = 14.dp, end = 14.dp,
            top = if (compact) 1.dp else 10.dp, bottom = 13.dp))
    }
}

@Composable
private fun Odds(pool: DrawPool) {
    Column(Modifier.fillMaxWidth().clip(PanelShape).background(Glass).border(1.dp, Frost, PanelShape)
        .padding(horizontal = 15.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(15.dp), tint = Gold)
            Spacer(Modifier.width(6.dp))
            Text("卡池概率", Modifier.weight(1f), color = Color.White,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("全包  ${pool.size} 张", color = Palette.NightText, style = MaterialTheme.typography.labelMedium)
        }
        for (tier in pool.tiers) {
            val tint = tier.rarity.light
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Image(painterResource(tier.rarity.cardBack), null, Modifier.width(15.dp).aspectRatio(CARD_RATIO))
                Text(tier.rarity.code, Modifier.width(54.dp), color = tint, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${tier.cards.size} 张", Modifier.widthIn(min = 37.dp),
                    color = Palette.NightText, style = MaterialTheme.typography.labelMedium)
                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Frost)) {
                    Box(Modifier.fillMaxWidth(pool.share(tier)).height(5.dp).clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(tint, Color.White))))
                }
                Text(pool.percentage(tier), Modifier.widthIn(min = 58.dp), textAlign = TextAlign.End, color = tint,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Text("仅按本包已有等级分配概率，同级卡片等概率。每抽独立，允许重复，无保底。",
            color = Palette.NightText, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DrawStats(session: DrawSession, pool: DrawPool, modifier: Modifier = Modifier, playing: Boolean = false) {
    val size = pool.size
    val count = (pool.cards.count { it.id in session.collected } - if (playing) session.added else 0).coerceAtLeast(0)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Text("累计 ${session.total} 抽", color = Palette.NightText, style = MaterialTheme.typography.labelLarge)
        Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Frost)) {
            Box(Modifier.fillMaxWidth(count.toFloat() / size).height(5.dp).clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(Palette.Lavender, Palette.Pink, Gold))))
        }
        Text("集齐 $count / $size", color = if (count == size) Gold else Palette.Mint,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DrawActions(hasResult: Boolean, playing: Boolean, onSkip: () -> Unit, onDraw: (Int) -> Unit) {
    Row(Modifier.widthIn(max = 500.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (playing) {
            DrawButton("跳过动画", primary = false, modifier = Modifier.weight(1f), onClick = onSkip)
        } else {
            DrawButton(if (hasResult) "再抽 1 次" else "单抽", primary = false, modifier = Modifier.weight(1f)) { onDraw(1) }
            DrawButton(if (hasResult) "再抽 10 次" else "十连抽", primary = true, modifier = Modifier.weight(1.26f)) { onDraw(10) }
        }
    }
}

@Composable
private fun DrawButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fill = if (primary) listOf(Color(0xFFFFE6A7), Color(0xFFFFB5A8), Color(0xFFFF9DC7))
        else listOf(Color(0xFF463274), Color(0xFF573A82))
    val ink = if (primary) Palette.Ink else Color.White
    Row(modifier.heightIn(min = 54.dp).cardPress(source).clip(RoundedCornerShape(17.dp))
        .background(Brush.linearGradient(fill))
        .border(1.dp, if (primary) Color(0xFFFFE4BC) else Palette.Lavender, RoundedCornerShape(17.dp))
        .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
        .padding(horizontal = 7.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(17.dp), tint = if (primary) Palette.Ink else Gold)
        Spacer(Modifier.width(6.dp))
        Text(label, color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun ResultTitle(session: DrawSession, pool: DrawPool, playing: Boolean, progress: () -> Float) {
    val single = session.results.size == 1
    val shown by remember(progress) {
        derivedStateOf { revealedCount(session.results, progress()) }
    }
    Text(when {
        playing -> "星光汇聚中…"
        single -> session.results.first().title
        else -> "十连结果"
    }, Modifier.padding(horizontal = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White,
        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleLarge)
    Text(when {
        playing -> if (shown == 0) "准备揭晓" else "已揭晓  $shown / ${session.results.size}"
        pool.cards.all { it.id in session.collected } -> "全套集齐  ✦  ${pool.size} / ${pool.size}"
        session.added > 0 -> "本轮新收集 ${session.added} 张"
        single -> "这张卡片已收集"
        else -> "这些卡片已收集"
    }, Modifier.padding(top = 4.dp), color = Gold, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun DrawGrid(
    session: DrawSession, playing: Boolean, progress: () -> Float, onOpen: (Int) -> Unit,
    height: Dp, tall: Boolean,
) {
    val single = session.results.size == 1
    val rows = if (single) listOf(1) else if (tall) listOf(3, 4, 3) else listOf(5, 5)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val gap = if (maxWidth < 350.dp) 7.dp else 11.dp
        val columns = rows.max()
        val fit = (maxWidth - 28.dp - gap * (columns - 1)) / columns
        val rowHeight = (height / rows.size) - if (tall) 21.dp else 16.dp
        val cardWidth = minOf(fit, if (single) 238.dp else 99.dp,
            (rowHeight * CARD_RATIO).coerceAtLeast(if (single) 122.dp else 48.dp))
        Column(Modifier.padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            var start = 0
            rows.forEach { amount ->
                val row = start
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(amount) { column ->
                        val index = row + column
                        DrawCard(session.results[index], index, single, index in session.newPositions, progress,
                            Modifier.width(cardWidth).aspectRatio(CARD_RATIO),
                            onOpen = if (playing) null else ({ onOpen(index) }))
                    }
                }
                Spacer(Modifier.height(if (tall) 19.dp else 15.dp))
                start += amount
            }
        }
    }
}

@Composable
private fun DrawMeta(session: DrawSession, pool: DrawPool, playing: Boolean, onOdds: () -> Unit) {
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        DrawStats(session, pool, playing = playing)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (playing) "跳过动画不会改变抽卡结果" else "轻点卡片查看大图",
                Modifier.weight(1f), color = Palette.NightText, style = MaterialTheme.typography.bodySmall)
            if (!playing) TextButton(onClick = onOdds) { Text("查看卡池", color = Gold) }
            else Spacer(Modifier.height(48.dp))
        }
    }
}
