package com.sinjunyoung.omega.scraper

import android.util.Log
import com.sinjunyoung.omega.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.net.URL
import java.net.URLEncoder

/**
 * ScreenScraper's API v2 (https://api.screenscraper.fr/api2): jeuInfos.php finds a game by checksum and file name, and
 * names the media to download. The HTTP status says what went wrong (as batocera's EmulationStation reads it): 404 is a
 * game it doesn't know; 429 too many requests at once (wait and ask again); 430 and 431 the day's limit; 401 and 423 the
 * API closed (to anonymous users, or for maintenance); 426 this software blacklisted; 403 a bad developer login.
 */
class ScreenScraper(private val user: String, private val password: String) {
    /** What to look a game up by: its file name always, its size and CRC-32 where they identify it. */
    data class Query(val systemId: Int, val name: String, val size: Long? = null, val crc: String? = null)

    data class MediaLink(val url: String, val format: String)

    sealed interface Lookup {
        data class Found(val game: ScrapedGame, val media: Map<ScrapedMediaKind, MediaLink>) : Lookup
        data object NotFound : Lookup
    }

    enum class StopReason {
        /** The day's requests are used up (430, 431). */
        QUOTA,

        /** The API is closed now: maintenance, or busy and closed to users without an account (401, 423). */
        CLOSED,

        /** Too many requests at once, still after waiting (429). */
        BUSY,

        /** The developer account was refused (403) or this software blacklisted (426): asking again won't help. */
        REFUSED,

        /** No answer, or one that can't be read. */
        NETWORK,
    }

    class Stop(val reason: StopReason, message: String) : IOException(message)

    /** How a media download went: [SAVED]; [UNAVAILABLE], not worth asking again; [LATER], worth another run. */
    enum class MediaResult { SAVED, UNAVAILABLE, LATER }

    /** Threads the account may use at once, from the last answer; 1 until one says otherwise. */
    @Volatile
    var maxThreads: Int = 1
        private set

    /** [query] as ScreenScraper knows it, with names and media picked by [regions] and [languages] in order. */
    fun lookup(query: Query, regions: List<String>, languages: List<String>, coverTypes: List<String>? = null): Lookup {
        val url = buildString {
            append(BASE_URL).append("/jeuInfos.php?devid=").append(encode(BuildConfig.SCREENSCRAPER_DEV_ID))
            append("&devpassword=").append(encode(BuildConfig.SCREENSCRAPER_DEV_PASSWORD))
            append("&softname=").append(SOFTWARE)
            append("&output=json")
            if (user.isNotEmpty() && password.isNotEmpty()) {
                append("&ssid=").append(encode(user)).append("&sspassword=").append(encode(password))
            }
            append("&systemeid=").append(query.systemId)
            append("&romtype=rom")
            append("&romnom=").append(encode(query.name))
            query.size?.let { append("&romtaille=").append(it) }
            query.crc?.let { append("&crc=").append(it) }
        }
        var attempt = 0
        while (true) {
            val response = get(url)
            when (response.code) {
                HttpURLConnection.HTTP_OK -> return parse(response.text(), regions, languages, coverTypes)
                HttpURLConnection.HTTP_NOT_FOUND -> return Lookup.NotFound
                // A request ScreenScraper can't use (a name it refuses): this game, not the run.
                HttpURLConnection.HTTP_BAD_REQUEST -> {
                    Log.w(TAG, "bad request for ${query.name}: ${response.text().take(200)}")
                    return Lookup.NotFound
                }
                429 -> {
                    if (++attempt >= RETRIES) throw Stop(StopReason.BUSY, "429 after $RETRIES tries")
                    Thread.sleep(BUSY_WAIT_MS * attempt)
                }
                430, 431 -> throw Stop(StopReason.QUOTA, "${response.code}: ${response.text().take(200)}")
                401, 423 -> throw Stop(StopReason.CLOSED, "${response.code}: ${response.text().take(200)}")
                403, 426 -> throw Stop(StopReason.REFUSED, "${response.code}: ${response.text().take(200)}")
                else -> throw Stop(StopReason.NETWORK, "HTTP ${response.code}")
            }
        }
    }

    /**
     * Downloads [link] to [target] through a temporary file, so a stop leaves no half file. An image under 256 bytes or a
     * video that isn't one (ScreenScraper answers some missing media with a small placeholder or an error text) is refused.
     * A busy server (429, 5xx) or a transfer cut short (a long video timing out) leaves this media for a later run; only
     * no network at all ([Stop]) stops the run, as the next look-up would fail the same way.
     */
    fun download(link: MediaLink, target: File, video: Boolean): MediaResult {
        val connection = open(link.url, if (video) VIDEO_TIMEOUT_MS else IMAGE_TIMEOUT_MS)
        val temporary = File(target.parentFile, "${target.name}.part")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                return if (code == 429 || code >= 500) MediaResult.LATER else MediaResult.UNAVAILABLE
            }
            val type = connection.contentType.orEmpty().lowercase()
            if (video && !type.startsWith("video/")) {
                return MediaResult.UNAVAILABLE
            }
            if (!video && type.startsWith("text/")) {
                return MediaResult.UNAVAILABLE
            }
            val size = connection.inputStream.use { input -> temporary.outputStream().use { input.copyTo(it, 64 * 1024) } }
            if (size < (if (video) MIN_VIDEO_BYTES else MIN_IMAGE_BYTES)) {
                temporary.delete()
                return MediaResult.UNAVAILABLE
            }
            target.delete()
            return if (temporary.renameTo(target)) MediaResult.SAVED else MediaResult.LATER
        } catch (e: IOException) {
            temporary.delete()
            if (e is UnknownHostException || e is ConnectException || e is NoRouteToHostException) {
                throw Stop(StopReason.NETWORK, "download failed: ${e.message}")
            }
            Log.w(TAG, "media left for later (${e.javaClass.simpleName}: ${e.message}): ${target.name}")
            return MediaResult.LATER
        } finally {
            connection.disconnect()
        }
    }

    private class Response(val code: Int, val body: ByteArray) {
        fun text(): String = String(body, Charsets.UTF_8)
    }

    private fun get(url: String): Response {
        val connection = open(url, LOOKUP_TIMEOUT_MS)
        return try {
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            Response(code, stream?.use { it.readBytes() } ?: ByteArray(0))
        } catch (e: IOException) {
            throw Stop(StopReason.NETWORK, e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, readTimeout: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            this.readTimeout = readTimeout
            setRequestProperty("User-Agent", SOFTWARE)
        }

    private fun parse(text: String, regions: List<String>, languages: List<String>, coverTypes: List<String>?): Lookup {
        // ScreenScraper sometimes leaves a comma before a closing bracket (as Skyscraper also works around).
        // An empty answer is the connection's fault: the run tries again later. One that can't be read is this game's
        // (stopping the run would stop on the same game every time): it counts as not found.
        if (text.isBlank()) {
            throw Stop(StopReason.NETWORK, "empty answer")
        }
        val json = try {
            JSONObject(text.replace(TRAILING_COMMA, "$1"))
        } catch (e: Exception) {
            Log.w(TAG, "unreadable answer: ${text.take(200)}")
            return Lookup.NotFound
        }
        val response = json.optJSONObject("response") ?: run {
            Log.w(TAG, "no response: ${text.take(200)}")
            return Lookup.NotFound
        }
        response.optJSONObject("ssuser")?.let { account ->
            account.optString("maxthreads").toIntOrNull()?.let { maxThreads = it.coerceIn(1, MAX_THREADS) }
        }
        val game = response.optJSONObject("jeu") ?: return Lookup.NotFound
        val title = pick(game.optJSONArray("noms"), "region", regions)
        // ScreenScraper's name for a broken match, as Skyscraper refuses it too.
        if (title == null || title.contains("ZZZ(notgame)", ignoreCase = true)) {
            return Lookup.NotFound
        }
        val scraped = ScrapedGame(
            found = true,
            scrapedAt = System.currentTimeMillis(),
            ssId = game.optString("id").toLongOrNull(),
            title = title,
            description = pick(game.optJSONArray("synopsis"), "langue", languages)?.trim(),
            genre = genres(game.optJSONArray("genres"), languages),
            developer = game.optJSONObject("developpeur")?.optString("text")?.takeIf { it.isNotBlank() },
            publisher = game.optJSONObject("editeur")?.optString("text")?.takeIf { it.isNotBlank() },
            players = game.optJSONObject("joueurs")?.optString("text")?.takeIf { it.isNotBlank() },
            rating = game.optJSONObject("note")?.optString("text")?.toFloatOrNull()?.let { (it / 20f).coerceIn(0f, 1f) },
            releaseDate = pick(game.optJSONArray("dates"), "region", regions),
        )
        val medias = game.optJSONArray("medias")
        val media = ScrapedMediaKind.entries.mapNotNull { kind ->
            val types = if (kind == ScrapedMediaKind.COVER && coverTypes != null) coverTypes else kind.ssTypes
            media(medias, types, regions)?.let { kind to it }
        }.toMap()
        return Lookup.Found(scraped, media)
    }

    /** The text of the entry of [array] whose [key] comes first in [order]; else one without [key]; else the first. */
    private fun pick(array: JSONArray?, key: String, order: List<String>): String? {
        val entries = array.objects().filter { it.optString("text").isNotBlank() }
        val chosen = order.firstNotNullOfOrNull { wanted -> entries.firstOrNull { it.optString(key).equals(wanted, ignoreCase = true) } }
            ?: entries.firstOrNull { it.optString(key).isEmpty() }
            ?: entries.firstOrNull()
        return chosen?.optString("text")
    }

    /** The main genres (principale 1) in the first of [languages] each has, two at most; any genre when none is main. */
    private fun genres(array: JSONArray?, languages: List<String>): String? {
        val genres = array.objects()
        val main = genres.filter { it.optString("principale") == "1" }.ifEmpty { genres }
        return main.mapNotNull { pick(it.optJSONArray("noms"), "langue", languages) }.distinct().take(2).joinToString(", ").takeIf { it.isNotEmpty() }
    }

    /** The media of the first of [types] there is, in the first of [regions] it has (or with no region, or any). */
    private fun media(array: JSONArray?, types: List<String>, regions: List<String>): MediaLink? {
        val medias = array.objects().filter { it.optString("url").isNotBlank() }
        for (type in types) {
            val ofType = medias.filter { it.optString("type") == type }
            if (ofType.isEmpty()) continue
            val chosen = regions.firstNotNullOfOrNull { wanted -> ofType.firstOrNull { it.optString("region").equals(wanted, ignoreCase = true) } }
                ?: ofType.firstOrNull { it.optString("region").isEmpty() }
                ?: ofType.first()
            return MediaLink(chosen.optString("url"), chosen.optString("format").ifBlank { "png" }.lowercase())
        }
        return null
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        private const val TAG = "OmegaScraper"
        private const val BASE_URL = "https://api.screenscraper.fr/api2"
        private const val SOFTWARE = "Omega"
        private const val RETRIES = 3
        private const val BUSY_WAIT_MS = 5_000L
        private const val MAX_THREADS = 4
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val LOOKUP_TIMEOUT_MS = 60_000
        private const val IMAGE_TIMEOUT_MS = 60_000
        private const val VIDEO_TIMEOUT_MS = 180_000
        private const val MIN_IMAGE_BYTES = 256L
        private const val MIN_VIDEO_BYTES = 4096L
        private val TRAILING_COMMA = Regex(""",(\s*[}\]])""")
    }
}
