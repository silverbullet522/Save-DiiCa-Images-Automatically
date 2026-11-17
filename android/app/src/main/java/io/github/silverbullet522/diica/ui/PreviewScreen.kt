package io.github.silverbullet522.diica.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.KIND_LABELS
import kotlin.math.roundToInt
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

@Composable
fun PreviewScreen(viewModel: GalleryViewModel, artistKey: String, packId: String, itemId: String, onBack: () -> Unit) {
    val pack = viewModel.pack(artistKey, packId)
    LaunchedEffect(viewModel.artists, pack == null) { if (pack == null) viewModel.requestPacks(artistKey) }
    val state = viewModel.detailState(packId)
    val items = viewModel.visibleItems(packId)
    val itemCount by rememberUpdatedState(items.size)
    val start = remember { items.indexOfFirst { it.id == itemId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { itemCount }
    var showBack by rememberSaveable { mutableStateOf(false) }
    val zoomStates = remember { mutableStateMapOf<Int, ZoomableState>() }
    val scope = rememberCoroutineScope()

    LightSystemBars()
    // Reaching the end of the loaded cards fetches the next page, as "下一张" does on the desktop.
    // Keyed on pack too: restored onto this page, the pack arrives after the first composition.
    LaunchedEffect(pack, pager.currentPage, items.size, state.loading) {
        if (pack != null && pager.currentPage >= items.size - 2 && !state.complete && !state.loading && state.error == null) {
            viewModel.requestNextPage(pack)
        }
    }

    Box(Modifier.fillMaxSize().background(Palette.Night)) {
        if (items.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Cyan)
        } else {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                key = { index -> items.getOrNull(index)?.id ?: index }) { page ->
                items.getOrNull(page)?.let { item ->
                    val back = showBack && item.backUri != null
                    // A fresh zoom state per side, so flipping starts fitted as on the desktop.
                    key(back) { CardImage(item, back) { zoomStates[page] = it } }
                    DisposableEffect(page) { onDispose { zoomStates.remove(page) } }
                }
            }
        }
        val current = items.getOrNull(pager.currentPage)
        val back = showBack && current?.backUri != null
        Column(Modifier.fillMaxWidth().background(Palette.Night.copy(alpha = 0.72f)).statusBarsPadding()
            .padding(end = 16.dp, top = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(current?.title ?: "", color = Color.White, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(current?.rarity, KIND_LABELS[current?.kind], if (back) "背面" else null)
                    if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = Palette.NightText,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Palette.Night.copy(alpha = 0.72f))
            .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            ZoomBar(zoomStates[pager.currentPage])
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                NightIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一张", enabled = pager.currentPage > 0) {
                    scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                }
                Spacer(Modifier.weight(1f))
                val total = if (viewModel.filters[packId]?.active == true) items.size
                    else state.header?.collection?.itemCount ?: items.size
                Text(if (items.isEmpty()) "" else "${pager.currentPage + 1} / $total", color = Palette.NightText,
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(14.dp))
                FilledTonalButton(onClick = { showBack = !showBack }, enabled = current?.backUri != null,
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Palette.NightButton,
                        contentColor = Color.White, disabledContainerColor = Palette.NightButton.copy(alpha = 0.5f),
                        disabledContentColor = Palette.NightText.copy(alpha = 0.4f))) {
                    Text(if (back) "查看正面" else "查看背面")
                }
                Spacer(Modifier.weight(1f))
                val canNext = pager.currentPage + 1 < items.size
                NightIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一张",
                    enabled = canNext || (!state.complete && !state.loading)) {
                    if (canNext) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    else if (pack != null) viewModel.requestNextPage(pack)
                }
            }
        }
    }
}

/** Full-size card (or back), with the grid's cached image shown until it arrives. */
@Composable
private fun CardImage(item: Item, back: Boolean, onState: (ZoomableState) -> Unit) {
    val context = LocalContext.current
    val zoomable = rememberZoomableState(ZoomSpec(maxZoomFactor = 4f))
    val imageState = rememberZoomableImageState(zoomable)
    LaunchedEffect(zoomable) { onState(zoomable) }
    val full = if (back) item.backUri ?: item.backMediumUri else item.uri ?: item.mediumUri
    val request = remember(full) {
        val cache = SingletonImageLoader.get(context).memoryCache
        val placeholder = (if (back) listOf(item.backMediumUri, item.backSmallUri) else listOf(item.mediumUri, item.smallUri))
            .firstOrNull { it != null && cache?.get(MemoryCache.Key(it)) != null }
        ImageRequest.Builder(context).data(full).placeholderMemoryCacheKey(placeholder).build()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ZoomableAsyncImage(model = request, contentDescription = item.title, state = imageState,
            modifier = Modifier.fillMaxSize().padding(vertical = 72.dp))
        if (!imageState.isImageDisplayed) CircularProgressIndicator(color = Palette.Cyan)
    }
}

/** Fit, zoom out, the scale relative to the image's pixels, and zoom in. */
@OptIn(ExperimentalTelephotoApi::class)
@Composable
private fun ZoomBar(zoomable: ZoomableState?) {
    val scope = rememberCoroutineScope()
    val transformation = zoomable?.contentTransformation
    val percent = if (transformation?.isSpecified == true) (transformation.scale.scaleX * 100).roundToInt() else null
    Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        NightIconButton(FitIcon, "适应屏幕", enabled = percent != null) {
            scope.launch { zoomable?.resetZoom() }
        }
        NightIconButton(MinusIcon, "缩小", enabled = percent != null) {
            scope.launch { zoomable?.zoomBy(1 / ZOOM_STEP, ZoomFocalPoint.viewportCenter()) }
        }
        Surface(shape = CircleShape, color = Palette.NightButton) {
            Text(percent?.let { "$it%" } ?: "—", Modifier.widthIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color.White, style = MaterialTheme.typography.labelLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, colors = IconButtonDefaults.iconButtonColors(
        contentColor = Color.White, disabledContentColor = Palette.NightText.copy(alpha = 0.35f))) {
        Icon(icon, contentDescription = label)
    }
}

/** White status and navigation bar icons over the dark preview, restored on exit. */
@Composable
private fun LightSystemBars() {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(view) {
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
