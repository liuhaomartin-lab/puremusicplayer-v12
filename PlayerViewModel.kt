package com.puremusic.player.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.puremusic.player.data.LocalMusicScanner
import com.puremusic.player.data.LyricsRepository
import com.puremusic.player.data.OnlineMusicRepository
import com.puremusic.player.model.LyricsCandidate
import com.puremusic.player.model.LyricsResult
import com.puremusic.player.model.OnlineAudioFile
import com.puremusic.player.model.OnlineTrackItem
import com.puremusic.player.model.Song
import com.puremusic.player.service.PlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val songs: List<Song> = emptyList(),
    val selectedFolder: String = "全部歌曲",
    val searchQuery: String = "",
    val isSelectionMode: Boolean = false,
    val selectedSongIds: Set<String> = emptySet(),
    val currentSong: Song? = null,
    val currentAlbumArt: Bitmap? = null,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val lyrics: LyricsResult? = null,
    val isLoadingLyrics: Boolean = false,
    val lyricsCandidates: List<LyricsCandidate> = emptyList(),
    val isSearchingCandidates: Boolean = false,
    val isScanning: Boolean = false,
    // 在线搜歌与直链下载状态
    val onlineResults: List<OnlineTrackItem> = emptyList(),
    val isSearchingOnline: Boolean = false,
    val expandedOnlineItemId: String? = null,
    val onlineItemFiles: Map<String, List<OnlineAudioFile>> = emptyMap(),
    val isLoadingOnlineFiles: Boolean = false,
    val downloadingUrl: String? = null,
    val statusMessage: String? = null
)

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val scanner = LocalMusicScanner(application)
    private val lyricsRepo = LyricsRepository(application)
    private val onlineRepo = OnlineMusicRepository(application)
    private val prefs = application.getSharedPreferences("pure_music_state", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var controller: MediaController? = null
    private var lastSaveTimestamp = 0L

    init {
        viewModelScope.launch {
            val saved = scanner.loadLibrary()
            _uiState.value = _uiState.value.copy(songs = saved)
            connectMediaController(saved)
        }
        startPositionUpdater()
    }

    private suspend fun connectMediaController(savedSongs: List<Song>) {
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val mc = MediaController.Builder(context, token).buildAsync().await()
        controller = mc
        mc.repeatMode = _uiState.value.repeatMode
        mc.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
                if (!isPlaying) {
                    savePlaybackProgress()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId ?: return
                val matched = _uiState.value.songs.find { it.id == id }
                if (matched != null && _uiState.value.currentSong?.id != matched.id) {
                    onSongActivated(matched, resetPosition = true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = mc.duration.takeIf { it > 0 } ?: _uiState.value.currentSong?.durationMs ?: 0L
                _uiState.value = _uiState.value.copy(durationMs = dur)
            }
        })

        val activeMediaId = mc.currentMediaItem?.mediaId
        if (activeMediaId != null && mc.mediaItemCount > 0) {
            val activeSong = savedSongs.find { it.id == activeMediaId }
            if (activeSong != null) {
                _uiState.value = _uiState.value.copy(
                    isPlaying = mc.isPlaying,
                    currentPositionMs = mc.currentPosition.coerceAtLeast(0L)
                )
                onSongActivated(activeSong, resetPosition = false)
            }
        } else {
            restorePlaybackProgress(mc, savedSongs)
        }
    }

    private fun startPositionUpdater() {
        viewModelScope.launch {
            while (isActive) {
                val mc = controller
                if (mc != null && mc.isPlaying) {
                    val pos = mc.currentPosition.coerceAtLeast(0L)
                    _uiState.value = _uiState.value.copy(
                        currentPositionMs = pos,
                        durationMs = mc.duration.takeIf { it > 0 } ?: _uiState.value.durationMs
                    )
                    val now = System.currentTimeMillis()
                    if (now - lastSaveTimestamp >= 2000L) {
                        lastSaveTimestamp = now
                        savePlaybackProgress()
                    }
                }
                delay(300)
            }
        }
    }

    private fun savePlaybackProgress() {
        val song = _uiState.value.currentSong ?: return
        if (song.uriString.startsWith("http")) return
        val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: _uiState.value.currentPositionMs
        val mc = controller
        val queueIds = if (mc != null && mc.mediaItemCount > 0) {
            (0 until mc.mediaItemCount).mapNotNull { mc.getMediaItemAt(it).mediaId }
        } else {
            listOf(song.id)
        }
        prefs.edit()
            .putString("last_song_id", song.id)
            .putLong("last_position_ms", pos)
            .putString("last_queue_ids", queueIds.joinToString("\n"))
            .apply()
    }

    private fun restorePlaybackProgress(mc: MediaController, allSongs: List<Song>) {
        val lastSongId = prefs.getString("last_song_id", null) ?: return
        val lastPos = prefs.getLong("last_position_ms", 0L).coerceAtLeast(0L)
        val queueIds = prefs.getString("last_queue_ids", null)
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val songMap = allSongs.associateBy { it.id }
        val queue = queueIds.mapNotNull { songMap[it] }.ifEmpty {
            listOfNotNull(songMap[lastSongId])
        }
        val targetSong = songMap[lastSongId] ?: return
        val startIndex = queue.indexOfFirst { it.id == targetSong.id }.coerceAtLeast(0)

        mc.setMediaItems(buildMediaItems(queue), startIndex, lastPos)
        mc.prepare()
        mc.pause()

        _uiState.value = _uiState.value.copy(
            currentPositionMs = lastPos,
            durationMs = targetSong.durationMs
        )
        onSongActivated(targetSong, resetPosition = false)
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true, statusMessage = "正在扫描文件夹...")
            val scanned = scanner.scanFolder(treeUri)
            mergeSongs(scanned)
        }
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isScanning = true, statusMessage = "正在导入歌曲...")
            val imported = scanner.importSingleFiles(uris)
            mergeSongs(imported)
        }
    }

    private suspend fun mergeSongs(newSongs: List<Song>) {
        val existingMap = _uiState.value.songs.associateBy { it.id }.toMutableMap()
        newSongs.forEach { existingMap[it.id] = it }
        val merged = existingMap.values.sortedBy { it.title.lowercase() }
        scanner.saveLibrary(merged)
        _uiState.value = _uiState.value.copy(
            songs = merged,
            isScanning = false,
            statusMessage = "已导入 ${newSongs.size} 首歌曲"
        )
    }

    fun searchOnlineMusic(query: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSearchingOnline = true,
                onlineResults = emptyList(),
                expandedOnlineItemId = null
            )
            val results = onlineRepo.searchArchive(query)
            _uiState.value = _uiState.value.copy(
                onlineResults = results,
                isSearchingOnline = false,
                statusMessage = if (results.isEmpty()) "未搜到相关开放曲库资源，可尝试英文关键词或直接粘贴音频链接" else null
            )
        }
    }

    fun toggleOnlineItem(item: OnlineTrackItem) {
        val currentExpanded = _uiState.value.expandedOnlineItemId
        if (currentExpanded == item.identifier) {
            _uiState.value = _uiState.value.copy(expandedOnlineItemId = null)
            return
        }
        _uiState.value = _uiState.value.copy(expandedOnlineItemId = item.identifier)
        if (_uiState.value.onlineItemFiles.containsKey(item.identifier)) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingOnlineFiles = true)
            val files = onlineRepo.getAudioFilesForItem(item.identifier)
            val updatedMap = _uiState.value.onlineItemFiles.toMutableMap()
            updatedMap[item.identifier] = files
            _uiState.value = _uiState.value.copy(
                onlineItemFiles = updatedMap,
                isLoadingOnlineFiles = false
            )
        }
    }

    fun streamOnlineUrl(url: String, title: String, artist: String, format: String = "STREAM") {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val onlineSong = Song(
            id = cleanUrl,
            uriString = cleanUrl,
            title = title.ifBlank { "在线音频" },
            artist = artist.ifBlank { "在线曲库" },
            album = "在线播放",
            durationMs = 0L,
            format = format,
            folderName = "在线播放"
        )
        val mc = controller ?: return
        mc.setMediaItems(buildMediaItems(listOf(onlineSong)), 0, 0L)
        mc.prepare()
        mc.play()
        onSongActivated(onlineSong, resetPosition = true)
        _uiState.value = _uiState.value.copy(statusMessage = "正在在线缓冲播放：${onlineSong.title}")
    }

    fun downloadAndSaveSong(url: String, title: String, artist: String, formatHint: String? = null) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                downloadingUrl = cleanUrl,
                statusMessage = "正在下载到本地 Music/PureMusic..."
            )
            val downloadedSong = onlineRepo.downloadAudioToLocal(cleanUrl, title, artist, formatHint)
            if (downloadedSong != null) {
                val existingMap = _uiState.value.songs.associateBy { it.id }.toMutableMap()
                existingMap[downloadedSong.id] = downloadedSong
                val merged = existingMap.values.sortedBy { it.title.lowercase() }
                scanner.saveLibrary(merged)
                _uiState.value = _uiState.value.copy(
                    songs = merged,
                    downloadingUrl = null,
                    statusMessage = "下载完成并已入库：${downloadedSong.title} (${downloadedSong.format})"
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    downloadingUrl = null,
                    statusMessage = "下载失败：该链接不支持直接下载，可尝试直接点击“在线播放”"
                )
            }
        }
    }

    fun selectFolder(folder: String) {
        _uiState.value = _uiState.value.copy(selectedFolder = folder)
    }

    fun updateSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun toggleSelectionMode(forceValue: Boolean? = null) {
        val next = forceValue ?: !_uiState.value.isSelectionMode
        _uiState.value = _uiState.value.copy(
            isSelectionMode = next,
            selectedSongIds = if (next) _uiState.value.selectedSongIds else emptySet()
        )
    }

    fun toggleSongSelection(songId: String) {
        val current = _uiState.value.selectedSongIds.toMutableSet()
        if (!current.add(songId)) {
            current.remove(songId)
        }
        _uiState.value = _uiState.value.copy(
            isSelectionMode = true,
            selectedSongIds = current
        )
    }

    fun selectAllVisible(visibleSongs: List<Song>) {
        val visibleIds = visibleSongs.map { it.id }.toSet()
        val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in _uiState.value.selectedSongIds }
        _uiState.value = _uiState.value.copy(
            selectedSongIds = if (allSelected) emptySet() else visibleIds
        )
    }

    fun playSelectedSongs(visibleSongs: List<Song>) {
        val selectedIds = _uiState.value.selectedSongIds
        val queue = visibleSongs.filter { it.id in selectedIds }
        if (queue.isEmpty()) return
        _uiState.value = _uiState.value.copy(isSelectionMode = false, selectedSongIds = emptySet())
        playSong(queue.first(), queue)
    }

    fun playFolderSongs(folderSongs: List<Song>) {
        if (folderSongs.isEmpty()) return
        playSong(folderSongs.first(), folderSongs)
    }

    fun playSong(song: Song, queue: List<Song>) {
        val mc = controller ?: return
        if (_uiState.value.currentSong?.id == song.id && mc.mediaItemCount > 0) {
            if (!mc.isPlaying) {
                mc.play()
            }
            return
        }

        val mediaItems = buildMediaItems(queue)
        val startIndex = queue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        mc.setMediaItems(mediaItems, startIndex, 0L)
        mc.prepare()
        mc.play()
        onSongActivated(song, resetPosition = true)
        savePlaybackProgress()
    }

    private fun buildMediaItems(queue: List<Song>): List<MediaItem> =
        queue.map { s ->
            MediaItem.Builder()
                .setMediaId(s.id)
                .setUri(Uri.parse(s.uriString))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(s.title)
                        .setArtist(s.artist)
                        .setAlbumTitle(s.album)
                        .build()
                )
                .build()
        }

    private fun onSongActivated(song: Song, resetPosition: Boolean) {
        _uiState.value = _uiState.value.copy(
            currentSong = song,
            currentPositionMs = if (resetPosition) 0L else _uiState.value.currentPositionMs,
            durationMs = song.durationMs,
            lyrics = null,
            isLoadingLyrics = true
        )
        viewModelScope.launch {
            val art = scanner.loadAlbumArt(song.uriString)
            if (_uiState.value.currentSong?.id == song.id) {
                _uiState.value = _uiState.value.copy(currentAlbumArt = art)
            }
        }
        viewModelScope.launch {
            val lrc = lyricsRepo.getLyricsForSong(song)
            if (_uiState.value.currentSong?.id == song.id) {
                _uiState.value = _uiState.value.copy(lyrics = lrc, isLoadingLyrics = false)
            }
        }
    }

    fun refreshLyricsAuto() {
        val song = _uiState.value.currentSong ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingLyrics = true)
            val lrc = lyricsRepo.getLyricsForSong(song, forceRefresh = true)
            if (_uiState.value.currentSong?.id == song.id) {
                _uiState.value = _uiState.value.copy(lyrics = lrc, isLoadingLyrics = false)
            }
        }
    }

    fun searchLyricsCandidates(query: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearchingCandidates = true, lyricsCandidates = emptyList())
            val list = lyricsRepo.searchCandidates(query)
            _uiState.value = _uiState.value.copy(lyricsCandidates = list, isSearchingCandidates = false)
        }
    }

    fun applyLyricsCandidate(candidate: LyricsCandidate) {
        val song = _uiState.value.currentSong ?: return
        viewModelScope.launch {
            val result = lyricsRepo.saveSelectedCandidate(song, candidate)
            _uiState.value = _uiState.value.copy(
                lyrics = result,
                lyricsCandidates = emptyList(),
                statusMessage = "已应用歌词：${candidate.trackName}"
            )
        }
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) {
            mc.pause()
            savePlaybackProgress()
        } else {
            mc.play()
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        _uiState.value = _uiState.value.copy(currentPositionMs = positionMs)
        savePlaybackProgress()
    }

    fun skipNext() {
        controller?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        controller?.seekToPreviousMediaItem()
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        val next = !mc.shuffleModeEnabled
        mc.shuffleModeEnabled = next
        _uiState.value = _uiState.value.copy(shuffleEnabled = next)
    }

    fun cycleRepeatMode() {
        val mc = controller ?: return
        val next = when (mc.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        mc.repeatMode = next
        _uiState.value = _uiState.value.copy(repeatMode = next)
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }

    override fun onCleared() {
        savePlaybackProgress()
        controller?.release()
        super.onCleared()
    }
}
