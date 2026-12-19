package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.silverbullet522.diica.R
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.artistResults

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistsScreen(viewModel: GalleryViewModel, actions: AppActions, onOpen: (ArtistRecord, Boolean) -> Unit) {
    val status by viewModel.download.collectAsState()
    var drawing by rememberSaveable { mutableStateOf(false) }
    val galleryState = rememberLazyGridState()
    val drawState = rememberLazyGridState()
    val gridState = if (drawing) drawState else galleryState
    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val settings = LocalGalleryPreferences.current
    val compact = settings.compact
    val motion = LocalGalleryMotion.current
    val saved = viewModel.savedDraws
    val artists = if (drawing) (viewModel.artists + saved.values.map { it.artist }).distinctBy { it.key }
        else viewModel.artists
    val played = remember(saved) { saved.values.groupBy { it.artist.key }.mapValues { (_, packs) -> packs.sumOf { it.total } } }
    val selectedKeys = if (drawing) played.keys else settings.favoriteKeys
    val results = remember(artists, query, selectedKeys) { artistResults(artists, query, selectedKeys) }
    val visible = if (favoritesOnly) results.favorites else results.all
    val focus = LocalFocusManager.current
    Scaffold(
        topBar = {
            Column {
                AppTopBar("DiiCa 图鉴", onBack = null, onSaveLocation = if (drawing) null else actions.showSaveLocation,
                    onRefresh = viewModel::refreshCatalog, showLogo = true)
                GalleryModes(drawing) { next ->
                    if (drawing != next) {
                        focus.clearFocus()
                        query = ""
                        favoritesOnly = false
                        drawing = next
                    }
                }
            }
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding()) {
                if (!drawing) DownloadPanel(status, viewModel::cancelDownload, viewModel::dismissDownload)
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = viewModel.catalogLoading && viewModel.artists.isNotEmpty(),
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
                    if (drawing) DrawTicket(saved.values) else CollectionTicket(when {
                        artists.isNotEmpty() && query.isNotBlank() -> "找到 ${visible.size} 位艺人"
                        artists.isNotEmpty() -> "共 ${artists.size} 位艺人"
                        viewModel.catalogLoading -> "正在读取艺人…"
                        else -> "共 0 位艺人"
                    })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SearchArtists(query, onChange = { query = it }, compact, onToggle = {
                            focus.clearFocus()
                            settings.toggleLayout()
                        })
                        ArtistTabs(favoritesOnly, results.all.size, results.favorites.size, drawing) {
                            focus.clearFocus()
                            favoritesOnly = it
                        }
                    }
                }
                if (drawing && viewModel.drawReadError) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NoticeCard("暂时无法读取本地抽卡记录", onRetry = viewModel::reloadDraws)
                    }
                }
                if (viewModel.catalogErrors.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        val local = drawing && saved.isNotEmpty()
                        NoticeCard(when {
                            local -> "部分来源连接失败，仍可使用本地保存的卡包。"
                            drawing -> "暂时无法连接 ${viewModel.catalogErrors.keys.joinToString("、")}，请检查网络。"
                            else -> "部分来源暂时无法读取：" + viewModel.catalogErrors.entries.joinToString("；") { "${it.key}：${it.value}" }
                        }, onRetry = viewModel::refreshCatalog, alert = !local)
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
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            val emptyFavorites = favoritesOnly && query.isBlank()
                            Icon(if (favoritesOnly && !drawing) Icons.Default.FavoriteBorder else Icons.Default.Search, null,
                                Modifier.size(36.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.height(10.dp))
                            Text(when {
                                emptyFavorites && drawing -> "还没有抽过卡"
                                favoritesOnly && drawing -> "已抽卡的艺人中没有匹配项"
                                emptyFavorites -> "还没有收藏艺人"
                                favoritesOnly -> "收藏中没有匹配的艺人"
                                else -> "没有匹配的艺人"
                            }, style = MaterialTheme.typography.titleMedium)
                            if (emptyFavorites && !drawing) Text("轻点艺人头像旁的爱心，即可在这里找到他们",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { query = ""; favoritesOnly = false; focus.clearFocus() }) {
                                Text("查看全部艺人")
                            }
                        }
                    }
                }
                itemsIndexed(visible, key = { _, artist -> artist.key }) { index, artist ->
                    val placement = if (motion) Modifier.animateItem(fadeInSpec = null) else Modifier
                    ArtistTile(artist, compact, placement.cardEntrance(index, gridState), drawing, played[artist.key], onClick = {
                        focus.clearFocus()
                        onOpen(artist, drawing)
                    })
                }
            }
        }
    }
}

@Composable
private fun ArtistTabs(favoritesOnly: Boolean, all: Int, favorites: Int, drawing: Boolean, onSelect: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (favorite in listOf(false, true)) {
            val selected = favoritesOnly == favorite
            val accent = if (favorite) colors.tertiary else colors.primary
            val tint = if (selected) accent else colors.onSurfaceVariant
            Box(Modifier.clip(RoundedCornerShape(8.dp)).selectable(selected, role = Role.Tab) { onSelect(favorite) },
                contentAlignment = Alignment.BottomCenter) {
                Row(Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (favorite && drawing) Icon(painterResource(R.drawable.ic_glint), null, Modifier.size(14.dp), tint = tint)
                    else if (favorite) Icon(if (selected) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        null, Modifier.size(17.dp), tint = tint)
                    Text(if (!favorite) "全部" else if (drawing) "已抽卡" else "收藏",
                        color = tint, style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    val chip = if (favorite) colors.tertiaryContainer else colors.primaryContainer
                    Text((if (favorite) favorites else all).toString(), color = tint,
                        modifier = Modifier.background(if (selected) chip else colors.surfaceContainerHighest, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
                if (selected) Box(Modifier.width(26.dp).height(3.dp).background(accent, CircleShape))
            }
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
private fun ArtistTile(artist: ArtistRecord, compact: Boolean, modifier: Modifier, drawing: Boolean,
                       played: Long?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val favorite = if (drawing) played != null else artist.key in LocalGalleryPreferences.current.favoriteKeys
    val outline = if (favorite) colors.tertiary.copy(alpha = 0.48f) else colors.outlineVariant
    val interactions = remember { MutableInteractionSource() }
    Surface(onClick = onClick, modifier = modifier.cardPress(interactions), interactionSource = interactions,
        shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, outline),
        color = colors.surface) {
        if (compact) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtistAvatar(artist.name, artist.avatarUri, Modifier.size(54.dp))
                Text(artist.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
                if (!drawing) ArtistFavorite(artist) else if (played != null) TypeChip("$played 抽")
            }
        } else {
            Box {
                Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 19.dp, bottom = 13.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ArtistAvatar(artist.name, artist.avatarUri, Modifier.widthIn(max = 102.dp).fillMaxWidth(0.92f).aspectRatio(1f))
                    Spacer(Modifier.height(8.dp))
                    Text(artist.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
                if (!drawing) ArtistFavorite(artist, Modifier.align(Alignment.TopEnd), corner = true)
                else if (played != null) Icon(painterResource(R.drawable.ic_glint), "已抽 $played 次",
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(25.dp)
                        .background(colors.tertiaryContainer, CircleShape).padding(5.dp), tint = colors.tertiary)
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
