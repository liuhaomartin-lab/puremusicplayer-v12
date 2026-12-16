package com.puremusic.player.model

data class Song(
    val id: String,
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val format: String,
    val folderName: String,
    val folderUriString: String? = null,
    val lrcUriString: String? = null
)

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class LyricsResult(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: String
)

data class LyricsCandidate(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val durationSec: Long,
    val rawText: String,
    val isSynced: Boolean
)

data class OnlineTrackItem(
    val identifier: String,
    val title: String,
    val artist: String
)

data class OnlineAudioFile(
    val fileName: String,
    val format: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val isLossless: Boolean
)
