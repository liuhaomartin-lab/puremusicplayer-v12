package com.puremusic.player.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.puremusic.player.model.LyricLine
import com.puremusic.player.model.LyricsCandidate
import com.puremusic.player.model.LyricsResult
import com.puremusic.player.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs

class LyricsRepository(private val context: Context) {

    private val cacheDir: File by lazy {
        File(context.filesDir, "lyrics_cache").apply { mkdirs() }
    }

    suspend fun getLyricsForSong(song: Song, forceRefresh: Boolean = false): LyricsResult? =
        withContext(Dispatchers.IO) {
            val cacheFile = File(cacheDir, "${md5(song.id)}.lrc")

            if (!forceRefresh && cacheFile.exists()) {
                val cached = cacheFile.readText(Charsets.UTF_8)
                if (cached.isNotBlank()) {
                    return@withContext parseLrcText(cached, source = "本地缓存")
                }
            }

            if (!song.lrcUriString.isNullOrBlank()) {
                try {
                    context.contentResolver.openInputStream(Uri.parse(song.lrcUriString))?.use { stream ->
                        val localText = stream.bufferedReader(Charsets.UTF_8).readText()
                        if (localText.isNotBlank()) {
                            cacheFile.writeText(localText, Charsets.UTF_8)
                            return@withContext parseLrcText(localText, source = "本地 LRC 文件")
                        }
                    }
                } catch (e: Exception) {
                    Log.w("LyricsRepository", "Read local lrc failed: ${e.message}")
                }
            }

            val (parsedArtist, parsedTitle) = extractArtistAndTitle(song)
            val durationSec = (song.durationMs / 1000L).takeIf { it > 0 }

            if (parsedArtist.isNotBlank() && parsedTitle.isNotBlank()) {
                val exact = fetchFromLrcLibGet(parsedTitle, parsedArtist, song.album, durationSec)
                if (exact != null) {
                    cacheFile.writeText(exact.rawText, Charsets.UTF_8)
                    return@withContext parseLrcText(exact.rawText, source = "LRCLIB 精准匹配")
                }
            }

            val query = listOf(parsedArtist, parsedTitle).filter { it.isNotBlank() }.joinToString(" ")
            val candidates = searchCandidates(query)
            if (candidates.isNotEmpty()) {
                val best = pickBestCandidate(candidates, parsedTitle, parsedArtist, durationSec)
                cacheFile.writeText(best.rawText, Charsets.UTF_8)
                return@withContext parseLrcText(best.rawText, source = "LRCLIB 智能匹配")
            }

            if (parsedArtist.isNotBlank() && parsedTitle.isNotBlank()) {
                val titleOnlyCandidates = searchCandidates(parsedTitle)
                if (titleOnlyCandidates.isNotEmpty()) {
                    val best = pickBestCandidate(titleOnlyCandidates, parsedTitle, parsedArtist, durationSec)
                    cacheFile.writeText(best.rawText, Charsets.UTF_8)
                    return@withContext parseLrcText(best.rawText, source = "LRCLIB 歌名匹配")
                }
            }

            null
        }

    suspend fun searchCandidates(query: String): List<LyricsCandidate> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val jsonStr = httpGet("https://lrclib.net/api/search?q=${encode(query.trim())}")
                    ?: return@withContext emptyList()
                val arr = JSONArray(jsonStr)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
                        val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
                        val raw = synced ?: plain ?: continue
                        add(
                            LyricsCandidate(
                                id = obj.optLong("id", i.toLong()),
                                trackName = obj.optString("trackName", ""),
                                artistName = obj.optString("artistName", ""),
                                albumName = obj.optString("albumName", ""),
                                durationSec = obj.optDouble("duration", 0.0).toLong(),
                                rawText = raw,
                                isSynced = synced != null
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("LyricsRepository", "LRCLIB search failed: ${e.message}")
                emptyList()
            }
        }

    suspend fun saveSelectedCandidate(song: Song, candidate: LyricsCandidate): LyricsResult =
        withContext(Dispatchers.IO) {
            val cacheFile = File(cacheDir, "${md5(song.id)}.lrc")
            cacheFile.writeText(candidate.rawText, Charsets.UTF_8)
            parseLrcText(candidate.rawText, source = "手动选择 · ${candidate.artistName} - ${candidate.trackName}")
        }

    private fun pickBestCandidate(
        candidates: List<LyricsCandidate>,
        targetTitle: String,
        targetArtist: String,
        targetDurationSec: Long?
    ): LyricsCandidate {
        val normTitle = normalize(targetTitle)
        val normArtist = normalize(targetArtist)

        return candidates.maxByOrNull { c ->
            var score = 0
            if (c.isSynced) score += 50

            val cTitle = normalize(c.trackName)
            val cArtist = normalize(c.artistName)

            if (normTitle.isNotEmpty()) {
                when {
                    cTitle == normTitle -> score += 60
                    cTitle.contains(normTitle) || normTitle.contains(cTitle) -> score += 30
                }
            }

            if (normArtist.isNotEmpty()) {
                when {
                    cArtist == normArtist -> score += 50
                    cArtist.contains(normArtist) || normArtist.contains(cArtist) -> score += 25
                }
            }

            if (targetDurationSec != null && c.durationSec > 0) {
                val diff = abs(c.durationSec - targetDurationSec)
                score += when {
                    diff <= 2 -> 60
                    diff <= 5 -> 40
                    diff <= 10 -> 15
                    diff > 25 -> -40
                    else -> 0
                }
            }
            score
        } ?: candidates.first()
    }

    private fun extractArtistAndTitle(song: Song): Pair<String, String> {
        val rawTitle = cleanTrackName(song.title)
        val rawArtist = if (song.artist == "未知艺术家" || song.artist == "在线曲库" || song.artist.isBlank()) "" else song.artist.trim()

        if (rawArtist.isNotBlank()) {
            val dashSplit = rawTitle.split(Regex("\\s+[-–—]\\s+"), limit = 2)
            val cleanTitle = if (dashSplit.size == 2 && normalize(dashSplit[0]) == normalize(rawArtist)) {
                dashSplit[1].trim()
            } else {
                rawTitle
            }
            return rawArtist to cleanTitle
        }

        val withoutTrackNum = rawTitle.replace(Regex("^\\d{1,3}[.\\s_-]+"), "").trim()
        val parts = withoutTrackNum.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2) {
            parts[0].trim() to parts[1].trim()
        } else {
            "" to withoutTrackNum
        }
    }

    private fun fetchFromLrcLibGet(
        trackName: String,
        artistName: String,
        albumName: String,
        durationSec: Long?
    ): LyricsCandidate? {
        return try {
            val params = buildList {
                add("track_name=${encode(trackName)}")
                add("artist_name=${encode(artistName)}")
                if (albumName.isNotBlank() && albumName != "未知专辑") add("album_name=${encode(albumName)}")
                if (durationSec != null) add("duration=$durationSec")
            }.joinToString("&")

            val jsonStr = httpGet("https://lrclib.net/api/get?$params") ?: return null
            val obj = JSONObject(jsonStr)
            val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
            val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
            val raw = synced ?: plain ?: return null
            LyricsCandidate(
                id = obj.optLong("id", 0L),
                trackName = obj.optString("trackName", trackName),
                artistName = obj.optString("artistName", artistName),
                albumName = obj.optString("albumName", albumName),
                durationSec = obj.optDouble("duration", 0.0).toLong(),
                rawText = raw,
                isSynced = synced != null
            )
        } catch (e: Exception) {
            Log.w("LyricsRepository", "LRCLIB get failed: ${e.message}")
            null
        }
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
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

    fun parseLrcText(raw: String, source: String): LyricsResult {
        val regex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
        val syncedLines = mutableListOf<LyricLine>()

        raw.lineSequence().forEach { line ->
            val matches = regex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val text = regex.replace(line, "").trim()
                if (text.isNotEmpty()) {
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = m.groupValues[3]
                        val ms = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        val totalMs = min * 60_000L + sec * 1_000L + ms
                        syncedLines.add(LyricLine(totalMs, text))
                    }
                }
            }
        }

        if (syncedLines.isNotEmpty()) {
            return LyricsResult(
                lines = syncedLines.sortedBy { it.timeMs },
                isSynced = true,
                source = source
            )
        }

        val plainLines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LyricLine(0L, it) }
            .toList()

        return LyricsResult(lines = plainLines, isSynced = false, source = source)
    }

    private fun cleanTrackName(raw: String): String {
        return raw
            .replace(Regex("""\.(mp3|flac|ape|wav|m4a|ogg|opus|aac|wma|alac|aiff|wv)$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\([^)]*(?:feat|ft|live|remix|ver|version|hq|sq|lossless)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[[^]]*]"""), "")
            .trim()
    }

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[\\s\\p{Punct}]"), "")

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun md5(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
