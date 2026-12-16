package com.puremusic.player.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.puremusic.player.model.OnlineAudioFile
import com.puremusic.player.model.OnlineTrackItem
import com.puremusic.player.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class OnlineMusicRepository(private val context: Context) {

    companion object {
        private val SUPPORTED_AUDIO_EXTS = setOf(
            "flac", "alac", "wav", "ape", "aiff", "wv",
            "mp3", "m4a", "ogg", "opus", "aac", "wma"
        )
        private val LOSSLESS_EXTS = setOf("flac", "alac", "wav", "ape", "aiff", "wv")
    }

    suspend fun searchArchive(query: String): List<OnlineTrackItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        try {
            val qExpr = "mediatype:(audio) AND (title:($clean) OR creator:($clean) OR subject:($clean))"
            val url = "https://archive.org/advancedsearch.php?q=${encode(qExpr)}" +
                "&fl[]=identifier,title,creator&sort[]=downloads+desc&rows=25&page=1&output=json"
            val json = httpGet(url) ?: return@withContext emptyList()
            val docs = JSONObject(json)
                .getJSONObject("response")
                .getJSONArray("docs")

            buildList {
                for (i in 0 until docs.length()) {
                    val d = docs.getJSONObject(i)
                    val id = d.optString("identifier", "").takeIf { it.isNotBlank() } ?: continue
                    val title = d.optString("title", id).ifBlank { id }
                    val creator = d.optString("creator", "未知艺术家").ifBlank { "未知艺术家" }
                    add(OnlineTrackItem(identifier = id, title = title, artist = creator))
                }
            }
        } catch (e: Exception) {
            Log.w("OnlineMusicRepo", "Archive search failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun getAudioFilesForItem(identifier: String): List<OnlineAudioFile> = withContext(Dispatchers.IO) {
        try {
            val json = httpGet("https://archive.org/metadata/$identifier/files") ?: return@withContext emptyList()
            val arr = JSONObject(json).optJSONArray("result") ?: return@withContext emptyList()

            buildList {
                for (i in 0 until arr.length()) {
                    val f = arr.getJSONObject(i)
                    val name = f.optString("name", "")
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext !in SUPPORTED_AUDIO_EXTS) continue
                    val size = f.optString("size", "0").toLongOrNull() ?: 0L
                    val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    val downloadUrl = "https://archive.org/download/$identifier/$encodedName"
                    add(
                        OnlineAudioFile(
                            fileName = name,
                            format = ext.uppercase(),
                            sizeBytes = size,
                            downloadUrl = downloadUrl,
                            isLossless = ext in LOSSLESS_EXTS
                        )
                    )
                }
            }.sortedWith(compareByDescending<OnlineAudioFile> { it.isLossless }.thenBy { it.fileName })
        } catch (e: Exception) {
            Log.w("OnlineMusicRepo", "Fetch files failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun downloadAudioToLocal(
        url: String,
        suggestedTitle: String,
        suggestedArtist: String,
        formatHint: String? = null
    ): Song? = withContext(Dispatchers.IO) {
        val ext = (formatHint ?: url.substringAfterLast('.', "").substringBefore('?'))
            .lowercase()
            .takeIf { it in SUPPORTED_AUDIO_EXTS } ?: "mp3"

        val safeName = suggestedTitle
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifBlank { "track_${System.currentTimeMillis()}" }
        val fileName = if (safeName.lowercase().endsWith(".$ext")) safeName else "$safeName.$ext"

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PureMusicPlayer/1.2.0 (Android)")
        }

        try {
            if (conn.responseCode !in 200..299) return@withContext null

            val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, guessMimeType(ext))
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/PureMusic")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    conn.inputStream.use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "PureMusic")
                    .apply { mkdirs() }
                val outFile = File(dir, fileName)
                outFile.outputStream().use { out ->
                    conn.inputStream.use { input -> input.copyTo(out) }
                }
                Uri.fromFile(outFile)
            }

            // 读取刚下载文件的时长与标签
            var title = suggestedTitle.ifBlank { fileName.substringBeforeLast('.') }
            var artist = suggestedArtist.ifBlank { "未知艺术家" }
            var album = "在线下载"
            var durationMs = 0L
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, savedUri)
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
                try { retriever.release() } catch (_: Exception) {}
            }

            Song(
                id = savedUri.toString(),
                uriString = savedUri.toString(),
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                format = ext.uppercase(),
                folderName = "PureMusic 下载"
            )
        } catch (e: Exception) {
            Log.e("OnlineMusicRepo", "Download failed: ${e.message}")
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun guessMimeType(ext: String): String = when (ext) {
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "ogg", "opus" -> "audio/ogg"
        "m4a", "aac", "alac" -> "audio/mp4"
        else -> "audio/mpeg"
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("User-Agent", "PureMusicPlayer/1.2.0 (Android)")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
