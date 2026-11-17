package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.silverbullet522.diica.data.ArtistRecord

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistsScreen(viewModel: GalleryViewModel, actions: AppActions, onOpen: (ArtistRecord) -> Unit) {
    val status by viewModel.download.collectAsState()
    val gridState = rememberLazyGridState()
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
            isRefreshing = viewModel.catalogLoading && viewModel.artists.isNotEmpty(),
            onRefresh = viewModel::refreshCatalog,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val subtitle = when {
                        viewModel.artists.isNotEmpty() -> "${viewModel.artists.size} 位"
                        viewModel.catalogLoading -> "正在读取公开艺人…"
                        else -> null
                    }
                    SectionTitle("艺人", subtitle, Modifier.padding(top = 8.dp, bottom = 4.dp))
                }
                if (viewModel.catalogErrors.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NoticeCard("部分来源暂时无法读取：" + viewModel.catalogErrors.entries.joinToString("；") { "${it.key}：${it.value}" },
                            onRetry = viewModel::refreshCatalog)
                    }
                }
                if (viewModel.artists.isEmpty() && !viewModel.catalogLoading && viewModel.catalogErrors.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NoticeCard("尚无可显示的公开艺人。", onRetry = viewModel::refreshCatalog, alert = false)
                    }
                }
                if (viewModel.artists.isEmpty() && viewModel.catalogLoading) {
                    items(12) { ArtistSkeleton() }
                }
                items(viewModel.artists, key = { it.key }) { artist ->
                    ArtistTile(artist, onClick = { onOpen(artist) })
                }
            }
        }
    }
}

@Composable
private fun ArtistTile(artist: ArtistRecord, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtistAvatar(artist.name, artist.avatarUri, Modifier.fillMaxWidth(0.9f).aspectRatio(1f))
        Spacer(Modifier.height(10.dp))
        Text(artist.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ArtistSkeleton() {
    Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Placeholder(Modifier.fillMaxWidth(0.9f).aspectRatio(1f), circle = true)
        Spacer(Modifier.height(12.dp))
        Placeholder(Modifier.width(64.dp).height(12.dp))
    }
}
