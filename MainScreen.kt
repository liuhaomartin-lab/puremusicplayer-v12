package com.puremusic.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.puremusic.player.model.LyricsCandidate
import com.puremusic.player.model.OnlineTrackItem
import com.puremusic.player.model.Song

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: PlayerUiState,
    onAddFolder: () -> Unit,
    onAddFiles: () -> Unit,
    onSelectFolder: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSelectionMode: (Boolean?) -> Unit,
    onToggleSongSelection: (String) -> Unit,
    onSelectAllVisible: (List<Song>) -> Unit,
    onPlaySelected: (List<Song>) -> Unit,
    onPlayFolder: (List<Song>) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onSearchOnline: (String) -> Unit,
    onToggleOnlineItem: (OnlineTrackItem) -> Unit,
    onStreamOnline: (String, String, String, String) -> Unit,
    onDownloadOnline: (String, String, String, String?) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onRefreshLyricsAuto: () -> Unit,
    onSearchLyricsCandidates: (String) -> Unit,
    onApplyLyricsCandidate: (LyricsCandidate) -> Unit,
    onClearStatus: () -> Unit
) {
    var showFullPlayer by remember { mutableStateOf(false) }
    var currentTab by remember { mutableIntStateOf(0) } // 0 = 本地曲库, 1 = 在线搜歌与下载
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            onClearStatus()
        }
    }

    val folders = remember(state.songs) {
        listOf("全部歌曲") + state.songs.map { it.folderName }.distinct().sorted()
    }

    val filteredSongs = remember(state.songs, state.selectedFolder, state.searchQuery) {
        state.songs.filter { song ->
            val matchFolder = state.selectedFolder == "全部歌曲" || song.folderName == state.selectedFolder
            val q = state.searchQuery.trim().lowercase()
            val matchQuery = q.isEmpty() ||
                song.title.lowercase().contains(q) ||
                song.artist.lowercase().contains(q) ||
                song.album.lowercase().contains(q)
            matchFolder && matchQuery
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "澄音 PureMusic",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "全格式播放 · ${state.songs.size} 首本地歌曲",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (currentTab == 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalIconButton(onClick = onAddFiles) {
                                Icon(Icons.Rounded.AudioFile, contentDescription = "添加单曲")
                            }
                            FilledTonalButton(
                                onClick = onAddFolder,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("添加文件夹")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 顶部双页签切换：本地曲库 / 在线搜歌与下载
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    ) {
                        Text("本地曲库")
                    }
                    SegmentedButton(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    ) {
                        Text("在线搜歌 / 链接")
                    }
                }

                if (currentTab == 0) {
                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("搜索本地歌名、歌手或专辑...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "清除")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (folders.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(folders) { folder ->
                                FilterChip(
                                    selected = state.selectedFolder == folder,
                                    onClick = { onSelectFolder(folder) },
                                    label = { Text(folder) }
                                )
                            }
                        }
                    }

                    if (filteredSongs.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Button(
                                onClick = { onPlayFolder(filteredSongs) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (state.selectedFolder == "全部歌曲") "播放全部 (${filteredSongs.size})"
                                    else "播放文件夹 (${filteredSongs.size})",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (state.isSelectionMode) {
                                    TextButton(onClick = { onSelectAllVisible(filteredSongs) }) {
                                        Text("全选")
                                    }
                                    TextButton(onClick = { onToggleSelectionMode(false) }) {
                                        Text("取消")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { onToggleSelectionMode(true) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("多选点歌")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (currentTab == 0 && state.isSelectionMode) {
                SelectionPlayBar(
                    selectedCount = state.selectedSongIds.size,
                    onPlaySelected = { onPlaySelected(filteredSongs) },
                    onCancel = { onToggleSelectionMode(false) }
                )
            } else {
                state.currentSong?.let { current ->
                    MiniPlayerBar(
                        song = current,
                        isPlaying = state.isPlaying,
                        onClick = { showFullPlayer = true },
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onNext
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (currentTab == 0) {
                if (state.isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (filteredSongs.isEmpty()) {
                    EmptyLibraryPlaceholder(
                        hasAnySong = state.songs.isNotEmpty(),
                        onAddFolder = onAddFolder,
                        onAddFiles = onAddFiles
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(filteredSongs, key = { it.id }) { song ->
                            val isCurrent = state.currentSong?.id == song.id
                            val isSelected = song.id in state.selectedSongIds
                            SongRow(
                                song = song,
                                isCurrent = isCurrent,
                                isSelectionMode = state.isSelectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (state.isSelectionMode) {
                                        onToggleSongSelection(song.id)
                                    } else {
                                        onPlaySong(song, filteredSongs)
                                    }
                                },
                                onLongClick = { onToggleSongSelection(song.id) }
                            )
                        }
                    }
                }
            } else {
                OnlineSearchTab(
                    state = state,
                    onSearchOnline = onSearchOnline,
                    onToggleOnlineItem = onToggleOnlineItem,
                    onStreamOnline = onStreamOnline,
                    onDownloadOnline = onDownloadOnline
                )
            }
        }
    }

    if (showFullPlayer && state.currentSong != null) {
        ModalBottomSheet(
            onDismissRequest = { showFullPlayer = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF12131A),
            dragHandle = null
        ) {
            FullPlayerSheet(
                state = state,
                onDismiss = { showFullPlayer = false },
                onTogglePlayPause = onTogglePlayPause,
                onSeek = onSeek,
                onNext = onNext,
                onPrevious = onPrevious,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onRefreshLyricsAuto = onRefreshLyricsAuto,
                onSearchLyricsCandidates = onSearchLyricsCandidates,
                onApplyLyricsCandidate = onApplyLyricsCandidate
            )
        }
    }
}

@Composable
private fun OnlineSearchTab(
    state: PlayerUiState,
    onSearchOnline: (String) -> Unit,
    onToggleOnlineItem: (OnlineTrackItem) -> Unit,
    onStreamOnline: (String, String, String, String) -> Unit,
    onDownloadOnline: (String, String, String, String?) -> Unit
) {
    var onlineQuery by remember { mutableStateOf("") }
    var directUrl by remember { mutableStateOf("") }
    var directTitle by remember { mutableStateOf("") }
    var showDirectUrlCard by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // 搜索框 + 直链展开开关
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = onlineQuery,
                onValueChange = { onlineQuery = it },
                placeholder = { Text("搜开放曲库（如 Mozart / Jazz / Piano）") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            FilledTonalIconButton(
                onClick = { onSearchOnline(onlineQuery) },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = "搜索")
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "数据源：Internet Archive 免费开放音频（含 FLAC 无损）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { showDirectUrlCard = !showDirectUrlCard }) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (showDirectUrlCard) "收起直链" else "粘贴直链")
            }
        }

        if (showDirectUrlCard) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = directUrl,
                        onValueChange = { directUrl = it },
                        label = { Text("音频直链 URL（.flac / .mp3 / .wav 等）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = directTitle,
                        onValueChange = { directTitle = it },
                        label = { Text("自定义歌名（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onStreamOnline(directUrl, directTitle, "在线直链", "STREAM")
                            },
                            enabled = directUrl.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("在线播放")
                        }
                        Button(
                            onClick = {
                                onDownloadOnline(directUrl, directTitle, "网络下载", null)
                            },
                            enabled = directUrl.isNotBlank() && state.downloadingUrl == null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("下载并入库")
                        }
                    }
                }
            }
        }

        if (state.isSearchingOnline || state.downloadingUrl != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }

        if (state.onlineResults.isEmpty() && !state.isSearchingOnline) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "输入关键词搜索免费正版音频（支持 FLAC 无损下载与在线试听），或点击右上角“粘贴直链”直接播放/下载外部音频网址。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(state.onlineResults, key = { it.identifier }) { item ->
                    val isExpanded = state.expandedOnlineItemId == item.identifier
                    val files = state.onlineItemFiles[item.identifier].orEmpty()

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onToggleOnlineItem(item) }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null
                                )
                            }

                            if (isExpanded) {
                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider()
                                Spacer(Modifier.height(8.dp))
                                if (state.isLoadingOnlineFiles && files.isEmpty()) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                } else if (files.isEmpty()) {
                                    Text(
                                        text = "该条目下没有可直接播放/下载的音频文件",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    files.take(15).forEach { f ->
                                        val sizeMb = if (f.sizeBytes > 0) "%.1f MB".format(f.sizeBytes / (1024f * 1024f)) else ""
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                color = if (f.isLossless) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = if (f.isLossless) "${f.format} 无损" else f.format,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (f.isLossless) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = f.fileName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (sizeMb.isNotEmpty()) {
                                                    Text(
                                                        text = sizeMb,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            IconButton(onClick = {
                                                onStreamOnline(
                                                    f.downloadUrl,
                                                    f.fileName.substringBeforeLast('.'),
                                                    item.artist,
                                                    f.format
                                                )
                                            }) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = "在线试听")
                                            }
                                            IconButton(
                                                enabled = state.downloadingUrl == null,
                                                onClick = {
                                                    onDownloadOnline(
                                                        f.downloadUrl,
                                                        f.fileName.substringBeforeLast('.'),
                                                        item.artist,
                                                        f.format
                                                    )
                                                }
                                            ) {
                                                Icon(Icons.Rounded.Download, contentDescription = "下载")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionPlayBar(
    selectedCount: Int,
    onPlaySelected: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "已选 $selectedCount 首歌曲",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onCancel) {
                    Text("取消")
                }
                Button(
                    onClick = onPlaySelected,
                    enabled = selectedCount > 0,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("播放已选")
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(
    hasAnySong: Boolean,
    onAddFolder: () -> Unit,
    onAddFiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.LibraryMusic,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (hasAnySong) "没有匹配的歌曲" else "曲库还是空的",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (hasAnySong) "试试换个关键词或切换文件夹" else "支持 MP3、FLAC、APE、WAV、OGG、Opus、M4A 等绝大部分格式",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (!hasAnySong) {
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onAddFolder) {
                    Text("添加音乐文件夹")
                }
                OutlinedButton(onClick = onAddFiles) {
                    Text("选择单曲")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .background(
                when {
                    isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    else -> Color.Transparent
                }
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() }
            )
            Spacer(Modifier.width(6.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(14.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${song.artist} · ${song.folderName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = song.format,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun MiniPlayerBar(
    song: Song,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "播放/暂停"
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "下一首")
            }
        }
    }
}

@Composable
private fun FullPlayerSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onRefreshLyricsAuto: () -> Unit,
    onSearchLyricsCandidates: (String) -> Unit,
    onApplyLyricsCandidate: (LyricsCandidate) -> Unit
) {
    val song = state.currentSong ?: return
    var showLyrics by remember { mutableStateOf(true) }
    var showManualSearchDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1F1B33), Color(0xFF0E0F14))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "收起", modifier = Modifier.size(30.dp))
            }
            Text(
                text = if (showLyrics) "歌词" else "正在播放",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row {
                IconButton(onClick = {
                    val defaultQuery = if (song.artist == "未知艺术家") song.title else "${song.artist} ${song.title}"
                    onSearchLyricsCandidates(defaultQuery)
                    showManualSearchDialog = true
                }) {
                    Icon(Icons.Rounded.ManageSearch, contentDescription = "切换/重搜歌词")
                }
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(
                        imageVector = if (showLyrics) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                        contentDescription = "切换封面与歌词"
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(targetState = showLyrics, label = "cover_lyrics") { lyricsMode ->
                if (!lyricsMode) {
                    CoverArtCard(state.currentAlbumArt, song)
                } else {
                    LyricsView(
                        state = state,
                        onRetry = onRefreshLyricsAuto,
                        onManualSearch = {
                            val defaultQuery = if (song.artist == "未知艺术家") song.title else "${song.artist} ${song.title}"
                            onSearchLyricsCandidates(defaultQuery)
                            showManualSearchDialog = true
                        }
                    )
                }
            }
        }

        Text(
            text = song.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${song.artist} · ${song.format}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(12.dp))

        val maxDur = state.durationMs.coerceAtLeast(1L)
        Slider(
            value = state.currentPositionMs.coerceIn(0L, maxDur).toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..maxDur.toFloat(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatTime(state.currentPositionMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "随机播放",
                    tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一首", modifier = Modifier.size(36.dp))
            }
            FloatingActionButton(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(64.dp)
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "播放/暂停",
                    modifier = Modifier.size(34.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "下一首", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onCycleRepeat) {
                val icon = when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne
                    else -> Icons.Rounded.Repeat
                }
                val tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Icon(icon, contentDescription = "循环模式", tint = tint)
            }
        }
    }

    if (showManualSearchDialog) {
        val defaultQuery = remember(song.id) {
            if (song.artist == "未知艺术家") song.title else "${song.artist} ${song.title}"
        }
        var customQuery by remember { mutableStateOf(defaultQuery) }

        AlertDialog(
            onDismissRequest = { showManualSearchDialog = false },
            title = { Text("搜索并选择歌词版本") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customQuery,
                            onValueChange = { customQuery = it },
                            label = { Text("歌名 / 歌手") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(onClick = { onSearchLyricsCandidates(customQuery) }) {
                            Icon(Icons.Rounded.Search, contentDescription = "搜索")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    when {
                        state.isSearchingCandidates -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        state.lyricsCandidates.isEmpty() -> {
                            Text(
                                text = "未搜到候选歌词，请精简关键词（如只留歌名）再试",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                                items(state.lyricsCandidates) { cand ->
                                    ListItem(
                                        headlineContent = {
                                            Text(cand.trackName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        },
                                        supportingContent = {
                                            val dur = if (cand.durationSec > 0) formatTime(cand.durationSec * 1000L) else "--:--"
                                            val tag = if (cand.isSynced) "逐行同步" else "纯文本"
                                            Text("${cand.artistName} · $dur · $tag", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        },
                                        modifier = Modifier.clickable {
                                            onApplyLyricsCandidate(cand)
                                            showManualSearchDialog = false
                                        }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManualSearchDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun CoverArtCard(bitmap: android.graphics.Bitmap?, song: Song) {
    Surface(
        modifier = Modifier
            .size(280.dp)
            .clip(RoundedCornerShape(24.dp)),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 8.dp
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = song.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(96.dp)
                )
            }
        }
    }
}

@Composable
private fun LyricsView(
    state: PlayerUiState,
    onRetry: () -> Unit,
    onManualSearch: () -> Unit
) {
    when {
        state.isLoadingLyrics -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("正在联网匹配歌词...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.lyrics == null || state.lyrics.lines.isEmpty() -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("暂未找到匹配歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRetry) { Text("重试匹配") }
                    FilledTonalButton(onClick = onManualSearch) { Text("手动选词") }
                }
            }
        }
        else -> {
            val lyrics = state.lyrics
            val activeIndex = remember(state.currentPositionMs, lyrics) {
                if (!lyrics.isSynced) -1
                else lyrics.lines.indexOfLast { it.timeMs <= state.currentPositionMs }
            }
            val listState = rememberLazyListState()

            LaunchedEffect(activeIndex) {
                if (activeIndex >= 0) {
                    listState.animateScrollToItem((activeIndex - 3).coerceAtLeast(0))
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = "来源: ${lyrics.source} · 如不准可点右上角搜词更换",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    itemsIndexed(lyrics.lines) { index, line ->
                        val isActive = index == activeIndex
                        Text(
                            text = line.text,
                            fontSize = if (isActive) 20.sp else 15.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
