package io.github.silverbullet522.diica.ui

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.KIND_LABELS
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.ZoomFocalPoint
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

private const val ZOOM_STEP = 1.25f

/** Icons not in material-icons-core, drawn on the same 24dp grid. */
private val MinusIcon = materialIcon(name = "Minus") {
    materialPath {
        moveTo(19f, 13f); horizontalLineTo(5f); verticalLineToRelative(-2f); horizontalLineToRelative(14f); close()
    }
}
private val FitIcon = materialIcon(name = "FitScreen") {
    materialPath {
        moveTo(4f, 9f); verticalLineTo(4f); horizontalLineTo(9f); verticalLineToRelative(2f); horizontalLineTo(6f)
        verticalLineToRelative(3f); close()
        moveTo(15f, 4f); horizontalLineToRelative(5f); verticalLineToRelative(5f); horizontalLineToRelative(-2f)
        verticalLineTo(6f); horizontalLineToRelative(-3f); close()
        moveTo(20f, 15f); verticalLineToRelative(5f); horizontalLineToRelative(-5f); verticalLineToRelative(-2f)
        horizontalLineToRelative(3f); verticalLineToRelative(-3f); close()
        moveTo(9f, 20f); horizontalLineTo(4f); verticalLineToRelative(-5f); horizontalLineToRelative(2f)
        verticalLineToRelative(3f); horizontalLineToRelative(3f); close()
    }
}

private val FlipIcon = materialIcon(name = "FlipCard") {
    materialPath {
        moveTo(4f, 5f); lineTo(10f, 3f); verticalLineTo(21f); lineTo(4f, 19f); close()
        moveTo(14f, 3f); lineTo(20f, 5f); verticalLineTo(19f); lineTo(14f, 21f); close()
        moveTo(16f, 6f); verticalLineTo(18f); lineTo(18f, 17.4f); verticalLineTo(6.6f); close()
    }
}

private val RotateIcon = materialIcon(name = "RotateCard") {
    materialPath {
        moveTo(2f, 8f)
        curveTo(5f, 0f, 16f, 0f, 21f, 7f)
        verticalLineTo(4f); horizontalLineTo(23f); verticalLineTo(11f)
        horizontalLineTo(16f); verticalLineTo(9f); horizontalLineTo(20f)
        curveTo(16f, 2f, 7f, 2f, 4f, 9f); close()
        moveTo(2f, 15f); lineTo(11f, 6f); lineTo(18f, 13f); lineTo(9f, 22f); close()
        moveTo(5f, 15f); lineTo(9f, 19f); lineTo(15f, 13f); lineTo(11f, 9f); close()
    }
}

@Composable
fun PreviewScreen(
    viewModel: GalleryViewModel, artistKey: String, packId: String, itemId: String,
    drawn: List<Item>? = null, drawIndex: Int = 0, onBack: () -> Unit,
) {
    val pack = viewModel.pack(artistKey, packId)
    LaunchedEffect(viewModel.artists, pack == null) { if (pack == null) viewModel.requestPacks(artistKey) }
    val state = viewModel.detailState(packId)
    val items = drawn ?: viewModel.visibleItems(packId)
    val itemCount by rememberUpdatedState(items.size)
    val start = remember { if (drawn != null) drawIndex else items.indexOfFirst { it.id == itemId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { itemCount }
    var showBack by rememberSaveable { mutableStateOf(false) }
    // Keep the outgoing card rotated until the swipe finishes, including cancelled swipes.
    val activePage = pager.settledPage
    var quarterTurns by rememberSaveable(activePage, showBack) { mutableIntStateOf(0) }
    val zoomStates = remember { mutableStateMapOf<Int, ZoomableState>() }
    val scope = rememberCoroutineScope()
    val motion = LocalGalleryMotion.current
    fun step(direction: Int) {
        scope.launch {
            val page = pager.currentPage + direction
            if (page in 0 until pager.pageCount) {
                if (motion) pager.animateScrollToPage(page, animationSpec = tween(330))
                else pager.scrollToPage(page)
            }
        }
    }

    if (drawn == null) LightSystemBars()
    // Reaching the end of the loaded cards fetches the next page, as "下一张" does on the desktop.
    // Keyed on pack too: restored onto this page, the pack arrives after the first composition.
    LaunchedEffect(pack, pager.currentPage, items.size, state.loading) {
        if (drawn == null && pack != null && pager.currentPage >= items.size - 2 &&
            !state.complete && !state.loading && state.error == null) {
            viewModel.requestNextPage(pack)
        }
    }

    val current = items.getOrNull(pager.currentPage)
    val back = showBack && current?.backUri != null
    val total = if (drawn != null || viewModel.filters[packId]?.active == true || state.complete) items.size
        else maxOf(state.header?.collection?.itemCount ?: 0, items.size)
    val canNext = pager.currentPage + 1 < items.size
    val tier = rarityStyle(current?.rarity) ?: if (drawn != null) RarityStyle.Normal else null
    val accent by animateColorAsState(if (back) Palette.Pink else tier?.light ?: Palette.Lavender,
        if (motion) tween(280) else snap(), label = "Stage light")

    // Allocate space for both toolbars, including cutouts, so even a fitted card
    // in landscape is fully visible. Zoom and pan are confined to the stage.
    BoxWithConstraints(Modifier.fillMaxSize().nightStage(accent).safeDrawingPadding()) {
        val compact = maxHeight < 480.dp
        val labelFits = maxWidth >= 352.dp && LocalDensity.current.fontScale <= 1.2f
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            PreviewHeader(current, tier, back, pager.currentPage, total, compact, labelFits, onBack,
                onFlip = { showBack = !showBack },
                onRotate = { quarterTurns++ })

            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
                when {
                    items.isNotEmpty() -> {
                        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 12.dp, beyondViewportPageCount = 1,
                            key = { index -> if (drawn != null) index else items.getOrNull(index)?.id ?: index }) { page ->
                            items.getOrNull(page)?.let { item ->
                                val showReverse = showBack && item.backUri != null
                                val turns = if (page == activePage) quarterTurns else 0
                                val modifier = if (motion) Modifier.deckPage(pager, page) else Modifier
                                PreviewCard(item, showReverse, turns, motion && page == activePage, modifier) {
                                    zoomStates[page] = it
                                }
                                DisposableEffect(page) { onDispose { zoomStates.remove(page) } }
                            }
                        }
                    }
                    pack == null && !viewModel.catalogLoading && viewModel.artist(artistKey) == null ->
                        RetryButton("重新读取艺人") { viewModel.refreshCatalog() }
                    pack == null && viewModel.packList(artistKey).error != null ->
                        RetryButton("重试读取卡包") { viewModel.requestPacks(artistKey) }
                    pack == null && viewModel.packList(artistKey).packs != null ->
                        Text("找不到这个卡包", color = Palette.NightText)
                    pack != null && state.error != null ->
                        RetryButton("重试读取卡片") { viewModel.requestNextPage(pack) }
                    state.complete -> Text("没有可预览的卡片", color = Palette.NightText)
                    else -> CircularProgressIndicator(color = Palette.Lavender)
                }
            }

            if (!canNext && pack != null && state.error != null && items.isNotEmpty()) {
                RetryButton("重试读取下一页") { viewModel.requestNextPage(pack) }
            }
            Row(Modifier.widthIn(max = 444.dp).fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = if (compact) 4.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                NightIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一张",
                    enabled = current != null && pager.currentPage > 0, filled = true) {
                    step(-1)
                }
                ZoomBar(zoomStates[pager.currentPage], accent, Modifier.weight(1f, fill = false))
                NightIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一张",
                    enabled = canNext || (pack != null && !state.complete && !state.loading && state.error == null),
                    filled = true) {
                    if (canNext) step(1)
                    else if (pack != null) viewModel.requestNextPage(pack)
                }
            }
        }
    }
}

/** Paint both spotlights behind the pager. The picture and gesture surface stay unmodified. */
private fun Modifier.nightStage(accent: Color) = drawWithCache {
    fun light(color: Color, origin: Offset, alpha: Float) = Brush.radialGradient(
        colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
        center = origin, radius = size.maxDimension.coerceAtLeast(1f) * 0.62f)
    val overhead = light(Color(0xFF936AFF), Offset(size.width * 0.1f, size.height * 0.16f), 0.32f)
    val reflected = light(accent, Offset(size.width * 0.9f, size.height * 0.84f), 0.18f)
    onDrawBehind {
        drawRect(Palette.Night)
        drawRect(overhead)
        drawRect(reflected)
    }
}

@Composable
private fun PreviewHeader(
    item: Item?, tier: RarityStyle?, back: Boolean, page: Int, total: Int, compact: Boolean, labelFits: Boolean,
    onBack: () -> Unit, onFlip: () -> Unit, onRotate: () -> Unit,
) {
    Row(Modifier.widthIn(max = 900.dp).fillMaxWidth()
        .padding(start = 4.dp, end = 4.dp, top = if (compact) 0.dp else 6.dp, bottom = if (compact) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        NightIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", enabled = true, filled = true, onClick = onBack)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(item?.title ?: "卡片预览", color = Color.White, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (item != null) {
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${page + 1} / $total", color = Color.White, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    if (tier != null) {
                        Spacer(Modifier.width(7.dp))
                        Row(Modifier.background(tier.light.copy(alpha = 0.15f), CircleShape)
                            .border(1.dp, tier.light.copy(alpha = 0.38f), CircleShape)
                            .clearAndSetSemantics { contentDescription = item.rarity ?: tier.code }
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(11.dp), tint = tier.light)
                            Spacer(Modifier.width(2.dp))
                            Text(tier.code, color = tier.light, fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    val side = if (back) "背面" else null
                    val kind = KIND_LABELS[item.kind]
                    val meta = listOfNotNull(side, item.rarity.takeIf { tier == null }, kind)
                    if (meta.isNotEmpty()) {
                        Text(meta.joinToString(" · "), Modifier.padding(start = 7.dp),
                            color = Palette.NightText, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (item?.backUri != null) {
            val flipLabel = if (back) "查看正面" else "查看背面"
            FilledTonalButton(onClick = onFlip, shape = RoundedCornerShape(15.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.widthIn(min = 48.dp),
                colors = ButtonDefaults.filledTonalButtonColors(contentColor = Palette.Ink,
                    containerColor = if (back) Palette.Pink else Palette.Lavender)) {
                if (labelFits) Text(flipLabel, fontWeight = FontWeight.Bold)
                else Icon(FlipIcon, flipLabel, Modifier.size(21.dp))
            }
            Spacer(Modifier.width(5.dp))
        }
        NightIconButton(RotateIcon, "顺时针旋转 90 度", enabled = item != null, filled = true, onClick = onRotate)
    }
}

@Composable
private fun RetryButton(text: String, onRetry: () -> Unit) {
    FilledTonalButton(onClick = onRetry, colors = ButtonDefaults.filledTonalButtonColors(
        contentColor = Palette.Ink, containerColor = Palette.Lavender)) {
        Text(text)
    }
}

/** Measure Telephoto in the card's axes so fit, pan limits and gestures use the rotated viewport. */
private fun Modifier.rotateCard(turns: Int): Modifier = if (turns % 4 == 0) this else layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val child = measurable.measure(if (turns % 2 == 1) Constraints.fixed(height, width) else constraints)
    layout(width, height) {
        child.placeWithLayer(0, 0) {
            rotationZ = (turns % 4) * 90f
            translationX = (width - child.width) / 2f
            translationY = (height - child.height) / 2f
        }
    }
}

/** Keep the current face visible until its replacement is decoded. A second tap reverses in place. */
@Composable
private fun PreviewCard(
    item: Item, back: Boolean, turns: Int, animate: Boolean, modifier: Modifier, onState: (ZoomableState) -> Unit,
) {
    val target = if (back) 1f else 0f
    val phase = remember { Animatable(target) }
    val flipping by remember(animate, target) { derivedStateOf { animate && phase.value != target } }
    val facingBack by remember(animate, back) { derivedStateOf { if (animate) phase.value >= 0.5f else back } }
    var prepared by remember(back) { mutableStateOf(false) }
    var loading by remember(back) { mutableStateOf(false) }
    LaunchedEffect(animate, back, prepared) {
        when {
            !animate -> phase.snapTo(target)
            prepared && flipping -> phase.animateTo(target, tween(470))
            flipping -> { delay(220); loading = true }
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        for (reverse in listOf(false, true)) {
            val incoming = reverse == back
            if (!incoming && !flipping) continue
            key(reverse) {
                val visible = reverse == facingBack
                var previousTurns by remember { mutableIntStateOf(turns) }
                if (incoming) SideEffect { previousTurns = turns }
                val orientation = if (incoming) turns else previousTurns
                val surface = if (visible) Modifier.zIndex(1f) else Modifier.clearAndSetSemantics { }
                val layer = if (flipping) surface.flipFace(phase, reverse) else surface
                Box(layer.fillMaxSize()) {
                    CardImage(item, reverse, orientation, animate, visible, incoming, if (flipping) phase else null,
                        onPrepared = { prepared = true }, onState = onState)
                }
            }
        }
        if (loading && !prepared && flipping) LoadingFace(back, Modifier.zIndex(2f).align(Alignment.BottomCenter))
    }
}

@Composable
private fun LoadingFace(back: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.padding(bottom = 6.dp)
        .background(Palette.Night.copy(alpha = 0.8f), CircleShape)
        .border(1.dp, Palette.Lavender.copy(alpha = 0.28f), CircleShape)
        .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), color = Palette.Lavender, strokeWidth = 2.dp)
        Text(if (back) "正在加载背面" else "正在加载正面", color = Palette.NightText,
            style = MaterialTheme.typography.labelMedium)
    }
}

/** Keep the decoder alive across quarter turns. Only the incoming face may release the flip. */
@Composable
private fun CardImage(
    item: Item, back: Boolean, turns: Int, animate: Boolean, visible: Boolean, incoming: Boolean,
    phase: Animatable<Float, AnimationVector1D>?, onPrepared: () -> Unit, onState: (ZoomableState) -> Unit,
) {
    val context = LocalContext.current
    val zoomable = rememberZoomableState(ZoomSpec(maxZoomFactor = 4f))
    val imageState = rememberZoomableImageState(zoomable)
    val angle = remember { Animatable(turns * 90f) }
    LaunchedEffect(zoomable, visible) { if (visible) onState(zoomable) }
    // Gesture input may interrupt a zoom reset. It must never interrupt the rotation itself.
    LaunchedEffect(turns) {
        if (angle.value != turns * 90f) zoomable.resetZoom(snap())
    }
    LaunchedEffect(turns, animate) {
        if (angle.value != turns * 90f) {
            if (animate && turns != 0) angle.animateTo(turns * 90f, tween(345))
            else angle.snapTo(turns * 90f)
        }
    }
    val full = if (back) item.backUri ?: item.backMediumUri ?: item.backSmallUri else item.uri ?: item.mediumUri ?: item.smallUri
    var attempt by remember(full) { mutableIntStateOf(0) }
    var failed by remember(full, attempt) { mutableStateOf(false) }
    val available = full == null || failed || imageState.isImageDisplayed
    LaunchedEffect(incoming, available) { if (incoming && available) onPrepared() }
    val request = remember(full, attempt) {
        val cache = SingletonImageLoader.get(context).memoryCache
        val placeholder = (if (back) listOf(item.backMediumUri, item.backSmallUri) else listOf(item.mediumUri, item.smallUri))
            .firstOrNull { it != null && cache?.get(MemoryCache.Key(it)) != null }
        ImageRequest.Builder(context).data(full).placeholderMemoryCacheKey(placeholder)
            .listener(onError = { _, _ -> failed = true }).build()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            full == null -> Text("暂无图片", color = Palette.NightText)
            failed -> RetryButton("重新加载图片") { attempt++ }
            else -> {
                val turn = if (animate && turns != 0) Modifier.turnFace(angle, turns, zoomable) else Modifier
                val reflection = if (phase != null) Modifier.turnReflection(phase, zoomable) else Modifier
                ZoomableAsyncImage(model = request, contentDescription = item.title, state = imageState,
                    modifier = Modifier.fillMaxSize().then(turn).rotateCard(turns).then(reflection))
                if (visible && !available && incoming) LoadingFace(back, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** Tap the percentage and fit icon to reset. Keeping this row compact leaves room for the image. */
@OptIn(ExperimentalTelephotoApi::class)
@Composable
private fun ZoomBar(zoomable: ZoomableState?, accent: Color, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val transformation = zoomable?.contentTransformation
    val percent = if (transformation?.isSpecified == true) (transformation.scale.scaleX * 100).roundToInt() else null
    Row(modifier.widthIn(max = 208.dp).fillMaxWidth().clip(CircleShape)
        .background(Palette.NightButton.copy(alpha = 0.74f))
        .border(1.dp, accent.copy(alpha = 0.32f), CircleShape),
        verticalAlignment = Alignment.CenterVertically) {
        NightIconButton(MinusIcon, "缩小", enabled = percent != null) {
            scope.launch { zoomable?.zoomBy(1 / ZOOM_STEP, ZoomFocalPoint.viewportCenter()) }
        }
        BoxWithConstraints(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
            .clickable(enabled = percent != null, role = Role.Button, onClickLabel = "适应屏幕") {
                scope.launch { zoomable?.resetZoom() }
            }, contentAlignment = Alignment.Center) {
            val showIcon = maxWidth >= 80.dp * LocalDensity.current.fontScale
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (showIcon) {
                    Icon(FitIcon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(percent?.let { "$it%" } ?: "—", color = Color.White, style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        NightIconButton(Icons.Default.Add, "放大", enabled = percent != null) {
            scope.launch { zoomable?.zoomBy(ZOOM_STEP, ZoomFocalPoint.viewportCenter()) }
        }
    }
}

@Composable
private fun NightIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val outline = if (filled) Modifier.size(48.dp).clip(CircleShape)
        .background(Color.White.copy(alpha = if (enabled) 0.12f else 0.04f))
        .border(1.dp, Color.White.copy(alpha = if (enabled) 0.18f else 0.08f), CircleShape) else Modifier
    IconButton(onClick = onClick, enabled = enabled, modifier = outline, colors = IconButtonDefaults.iconButtonColors(
        contentColor = Color.White, disabledContentColor = Palette.NightText.copy(alpha = 0.38f))) {
        Icon(icon, contentDescription = label)
    }
}

/** White status and navigation bar icons over the dark preview, restored on exit. */
@Composable
internal fun LightSystemBars() {
    val view = LocalView.current
    val dark = LocalGalleryDark.current
    DisposableEffect(view, dark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = !dark
            controller?.isAppearanceLightNavigationBars = !dark
        }
    }
}
