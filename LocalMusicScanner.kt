package com.puremusic.player.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.puremusic.player.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LocalMusicScanner(private val context: Context) {

    companion object {
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "alac", "ape", "wav", "ogg", "opus", "aac",
            "m4a", "wma", "ac3", "eac3", "dts", "amr", "aiff", "aif",
            "wv", "mpc", "tta", "mka", "webm", "3gp", "mid", "midi"
        )
        private const val LIBRARY_FILE = "music_library.json"
    }

    suspend fun scanFolder(treeUri: Uri): List<Song> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }

        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val folderName = rootDoc.name ?: "本地文件夹"
        val songs = mutableListOf<Song>()
        traverseDocumentTree(rootDoc, folderName, treeUri.toString(), songs)
        songs
    }

    suspend fun importSingleFiles(uris: List<Uri>): List<Song> = withContext(Dispatchers.IO) {
        val songs = mutableListOf<Song>()
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {}

            val doc = DocumentFile.fromSingleUri(context, uri)
            val fileName = doc?.name ?: uri.lastPathSegment ?: "未知歌曲"
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext in AUDIO_EXTENSIONS || doc?.type?.startsWith("audio/") == true) {
                songs.add(extractSongMetadata(uri, fileName, ext.uppercase().ifBlank { "AUDIO" }, "单曲导入", null, null))
            }
        }
        songs
    }

    private fun traverseDocumentTree(
        dir: DocumentFile,
        folderName: String,
        folderUriString: String,
        outSongs: MutableList<Song>
    ) {
        val children = dir.listFiles()
        val lrcMap = children
            .filter { it.isFile && it.name?.lowercase()?.endsWith(".lrc") == true }
            .associate { it.name!!.substringBeforeLast('.').lowercase() to it.uri.toString() }

        for (child in children) {
            if (child.isDirectory) {
                traverseDocumentTree(child, child.name ?: folderName, folderUriString, outSongs)
            } else if (child.isFile) {
                val name = child.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                val mime = child.type ?: ""
                if (ext in AUDIO_EXTENSIONS || mime.startsWith("audio/")) {
                    val baseName = name.substringBeforeLast('.').lowercase()
                    val matchedLrc = lrcMap[baseName]
                    outSongs.add(
                        extractSongMetadata(
                            uri = child.uri,
                            fileName = name,
                            format = ext.uppercase().ifBlank { "AUDIO" },
                            folderName = folderName,
                            folderUriString = folderUriString,
                            lrcUriString = matchedLrc
                        )
                    )
                }
            }
        }
    }

    private fun extractSongMetadata(
        uri: Uri,
        fileName: String,
        format: String,
        folderName: String,
        folderUriString: String?,
        lrcUriString: String?
    ): Song {
        val retriever = MediaMetadataRetriever()
        var title = fileName.substringBeforeLast('.')
        var artist = "未知艺术家"
        var album = "未知专辑"
        var durationMs = 0L

        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it.trim() }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }?.let { artist = it.trim() }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { album = it.trim() }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        return Song(
            id = uri.toString(),
            uriString = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            format = format,
            folderName = folderName,
            folderUriString = folderUriString,
            lrcUriString = lrcUriString
        )
    }

    suspend fun loadAlbumArt(uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        if (uriString.startsWith("http://") || uriString.startsWith("https://")) {
            return@withContext null
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val bytes = retriever.embeddedPicture ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }

    suspend fun saveLibrary(songs: List<Song>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        songs.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("uriString", s.uriString)
                put("title", s.title)
                put("artist", s.artist)
                put("album", s.album)
                put("durationMs", s.durationMs)
                put("format", s.format)
                put("folderName", s.folderName)
                put("folderUriString", s.folderUriString ?: JSONObject.NULL)
                put("lrcUriString", s.lrcUriString ?: JSONObject.NULL)
            })
        }
        File(context.filesDir, LIBRARY_FILE).writeText(arr.toString(), Charsets.UTF_8)
    }

    suspend fun loadLibrary(): List<Song> = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, LIBRARY_FILE)
        if (!file.exists()) return@withContext emptyList()
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Song(
                            id = o.getString("id"),
                            uriString = o.getString("uriString"),
                            title = o.getString("title"),
                            artist = o.getString("artist"),
                            album = o.getString("album"),
                            durationMs = o.getLong("durationMs"),
                            format = o.getString("format"),
                            folderName = o.getString("folderName"),
                            folderUriString = o.optString("folderUriString").takeIf { it.isNotBlank() && it != "null" },
                            lrcUriString = o.optString("lrcUriString").takeIf { it.isNotBlank() && it != "null" }
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
