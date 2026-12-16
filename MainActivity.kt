package com.puremusic.player

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.puremusic.player.ui.MainScreen
import com.puremusic.player.ui.PlayerViewModel
import com.puremusic.player.ui.theme.PureMusicTheme

class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            PureMusicTheme {
                val state by viewModel.uiState.collectAsState()

                val folderLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) {
                        viewModel.importFolder(uri)
                    }
                }

                val filesLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenMultipleDocuments()
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.importFiles(uris)
                    }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.POST_NOTIFICATIONS,
                                Manifest.permission.READ_MEDIA_AUDIO
                            )
                        )
                    } else {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                    }
                }

                MainScreen(
                    state = state,
                    onAddFolder = { folderLauncher.launch(null) },
                    onAddFiles = { filesLauncher.launch(arrayOf("audio/*", "*/*")) },
                    onSelectFolder = viewModel::selectFolder,
                    onSearchChange = viewModel::updateSearchQuery,
                    onToggleSelectionMode = viewModel::toggleSelectionMode,
                    onToggleSongSelection = viewModel::toggleSongSelection,
                    onSelectAllVisible = viewModel::selectAllVisible,
                    onPlaySelected = viewModel::playSelectedSongs,
                    onPlayFolder = viewModel::playFolderSongs,
                    onPlaySong = viewModel::playSong,
                    onSearchOnline = viewModel::searchOnlineMusic,
                    onToggleOnlineItem = viewModel::toggleOnlineItem,
                    onStreamOnline = viewModel::streamOnlineUrl,
                    onDownloadOnline = viewModel::downloadAndSaveSong,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSeek = viewModel::seekTo,
                    onNext = viewModel::skipNext,
                    onPrevious = viewModel::skipPrevious,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onRefreshLyricsAuto = viewModel::refreshLyricsAuto,
                    onSearchLyricsCandidates = viewModel::searchLyricsCandidates,
                    onApplyLyricsCandidate = viewModel::applyLyricsCandidate,
                    onClearStatus = viewModel::clearStatusMessage
                )
            }
        }
    }
}
