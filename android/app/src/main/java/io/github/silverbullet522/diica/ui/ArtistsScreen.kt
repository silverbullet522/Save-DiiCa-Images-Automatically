package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.filterArtists

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistsScreen(viewModel: GalleryViewModel, actions: AppActions, onOpen: (ArtistRecord) -> Unit) {
    val status by viewModel.download.collectAsState()
    val gridState = rememberLazyGridState()
    var query by rememberSaveable { mutableStateOf("") }
    var compact by rememberSaveable { mutableStateOf(false) }
    val artists = viewModel.artists
    val visible = remember(artists, query) { filterArtists(artists, query) }
    val focus = LocalFocusManager.current
    Scaffold(
        topBar = {
            AppTopBar("DiiCa 图鉴", onBack = null, onSaveLocation = actions.showSaveLocation,
                onRefresh = viewModel::refreshCatalog, showLogo = true)
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding()) {
                DownloadPanel(status, viewModel::cancelDownload, viewModel::dismissDownload)
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = viewModel.catalogLoading && artists.isNotEmpty(),
            onRefresh = viewModel::refreshCatalog,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (compact) 280.dp else 98.dp),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CollectionBanner(when {
                        artists.isNotEmpty() && query.isNotBlank() -> "找到 ${visible.size} 位艺人"
                        artists.isNotEmpty() -> "共 ${artists.size} 位艺人"
                        viewModel.catalogLoading -> "正在读取艺人…"
                        else -> "共 0 位艺人"
                    })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchArtists(query, onChange = { query = it }, compact, onToggle = {
                        focus.clearFocus()
                        compact = !compact
                    })
                }
                if (viewModel.catalogErrors.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NoticeCard("部分来源暂时无法读取：" + viewModel.catalogErrors.entries.joinToString("；") { "${it.key}：${it.value}" },
                            onRetry = viewModel::refreshCatalog)
                    }
                }
                if (artists.isEmpty() && !viewModel.catalogLoading && viewModel.catalogErrors.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NoticeCard("尚无可显示的公开艺人。", onRetry = viewModel::refreshCatalog, alert = false)
                    }
                }
                if (visible.isEmpty() && viewModel.catalogLoading) {
                    items(if (compact) 6 else 12) { ArtistSkeleton(compact) }
                } else if (visible.isEmpty() && artists.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("没有匹配的艺人", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { query = ""; focus.clearFocus() }) { Text("查看全部艺人") }
                        }
                    }
                }
                items(visible, key = { it.key }) { artist ->
                    ArtistTile(artist, compact, onClick = {
                        focus.clearFocus()
                        onOpen(artist)
                    })
                }
            }
        }
    }
}

/** Keep the artwork on the right and let larger accessibility text grow the banner vertically. */
@Composable
private fun CollectionBanner(count: String) {
    val dark = isSystemInDarkTheme()
    val base = if (dark) Color(0xFF352854) else Color(0xFFECE6FF)
    val accent = if (dark) Palette.Lavender else Color(0xFF5C36BF)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(base)) {
        val bannerHeight = (maxWidth * 0.36f).coerceIn(112.dp, 170.dp)
        val artWidth = minOf(bannerHeight * 1.5f, maxWidth * 0.56f)
        Box(Modifier.matchParentSize()) {
            Box(Modifier.align(Alignment.CenterEnd).width(artWidth).fillMaxHeight()) {
                Image(painterResource(R.drawable.collection_stage), contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to base, 0.25f to base.copy(alpha = 0f), 1f to base.copy(alpha = 0f))))
            }
        }
        Column(Modifier.widthIn(max = maxWidth - artWidth * 0.72f).heightIn(min = bannerHeight)
            .padding(start = 18.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(14.dp), tint = accent)
                Spacer(Modifier.width(5.dp))
                Text("DiiCa COLLECTION", color = accent, style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.Bold)
            }
            Text("艺人图鉴", Modifier.padding(vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                color = if (dark) Color.White else Palette.Ink)
            Text(count, color = accent, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SearchArtists(query: String, onChange: (String) -> Unit, compact: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query, onValueChange = onChange, modifier = Modifier.weight(1f), singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(17.dp),
            placeholder = { Text("搜索艺人", style = MaterialTheme.typography.bodyMedium) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Close, "清除搜索") } }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
                unfocusedBorderColor = colors.outlineVariant, focusedLeadingIconColor = colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        Surface(onClick = onToggle, modifier = Modifier.size(54.dp), shape = RoundedCornerShape(17.dp),
            color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(if (compact) R.drawable.ic_gallery_grid else R.drawable.ic_gallery_list),
                    if (compact) "切换到网格" else "切换到列表", tint = colors.primary)
            }
        }
    }
}

@Composable
private fun ArtistTile(artist: ArtistRecord, compact: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, colors.outlineVariant),
        color = colors.surface) {
        if (compact) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtistAvatar(artist.name, artist.avatarUri, Modifier.size(54.dp))
                Text(artist.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.primary)
            }
        } else {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 13.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                ArtistAvatar(artist.name, artist.avatarUri, Modifier.widthIn(max = 102.dp).fillMaxWidth(0.94f).aspectRatio(1f))
                Spacer(Modifier.height(8.dp))
                Text(artist.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ArtistSkeleton(compact: Boolean) {
    Surface(shape = RoundedCornerShape(18.dp)) {
        if (compact) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Placeholder(Modifier.size(54.dp), circle = true)
                Spacer(Modifier.width(12.dp))
                Placeholder(Modifier.fillMaxWidth(0.5f).height(14.dp))
            }
        } else {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Placeholder(Modifier.widthIn(max = 102.dp).fillMaxWidth(0.94f).aspectRatio(1f), circle = true)
                Spacer(Modifier.height(12.dp))
                Placeholder(Modifier.width(64.dp).height(12.dp))
            }
        }
    }
}
