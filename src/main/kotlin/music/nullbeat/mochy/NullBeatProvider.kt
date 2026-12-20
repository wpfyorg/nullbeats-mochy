package music.nullbeat.mochy

import com.mochyy.mochymusic.module.*
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.CancellationException

private const val ORIGIN = "https://nullbeat.thevolecitor.qzz.io"
private val manifest = Regex("${Regex.escape(ORIGIN)}/[A-Za-z0-9_-]+/manifest\\.json")

class NullBeatProvider : SourceModule, ModuleFields {
    override val info = ModuleInfo(
        id = "nullbeat.source", name = "NullBeat", version = "1.0.2",
        description = "Audio from NullBeat via TorBox. Set your manifest URL in Options.",
    )
    override val fields = listOf(ModuleField(
        id = "manifest", label = "NullBeat manifest URL", kind = FieldKind.Text,
        hint = "$ORIGIN/…/manifest.json",
        description = "Paste the link from Install Addon. It contains your TorBox key. Keep it private.",
    ))

    private lateinit var host: ModuleHost

    override fun attach(host: ModuleHost) {
        this.host = host
    }

    override fun onFields(values: Map<String, String>) {
        // On sandbox restart Mochy reattaches the host without replaying the settings.
        host.storage.set("manifest", values["manifest"]?.trim()?.takeIf(manifest::matches))
    }

    override suspend fun diagnose(track: TrackQuery, picks: Map<String, String>, report: (DiagnosticStep) -> Unit): ResolveResult {
        val result = resolve(track, picks)
        val detail = when (result) {
            is ResolveResult.Found -> "Matched recording and received a stream URL."
            is ResolveResult.NotFound -> result.reason
            is ResolveResult.Unavailable -> result.reason
        }
        report(DiagnosticStep("NullBeat", result is ResolveResult.Found, detail))
        return result
    }

    override suspend fun resolve(track: TrackQuery, picks: Map<String, String>): ResolveResult {
        return try {
            val root = host.storage.get("manifest")?.takeIf(manifest::matches)?.removeSuffix("/manifest.json")
                ?: return ResolveResult.Unavailable("Set your NullBeat manifest URL in Options.")
            val match = find(root, track) ?: return ResolveResult.NotFound("No matching NullBeat recording.")
            val song = match.track
            // NullBeat uses a colon between the two IDs of an Atmos/stereo pair.
            val stream = get("$root/stream/${encode(song.id).replace("%3A", ":")}")
                ?: return ResolveResult.NotFound("No stream available for this recording.")
            val url = stream.text("url") ?: return ResolveResult.Unavailable("NullBeat returned no stream URL.")
            val uri = URI(url)
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
            val codec = stream.text("format")?.uppercase()
            val format = when {
                codec == "HLS" || uri.path.endsWith(".m3u8", true) -> StreamFormat.Hls
                codec == "DASH" || uri.path.endsWith(".mpd", true) -> StreamFormat.Dash
                else -> StreamFormat.Progressive
            }
            val headers = (stream["headers"] as? JsonObject)?.mapValues { (_, value) ->
                value.jsonPrimitive.content.also { require(it.none { c -> c.isISOControl() }) }
            }.orEmpty()
            ResolveResult.Found(SourceStream(
                url, format, headers, sourceLabel = info.name,
                qualityLabel = stream.text("quality") ?: codec ?: info.name,
                codec = codec?.takeIf { it in setOf("FLAC", "AAC", "MP3", "ALAC", "OPUS", "EAC3") },
                matched = MatchedTrack(song.id, song.title, song.artist, song.album, song.durationMs, match.score),
            ))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServiceError) {
            ResolveResult.Unavailable(e.reason)
        } catch (_: Exception) {
            // Network and parsing exceptions may contain the personal URL or signed stream links.
            ResolveResult.Unavailable("Could not read NullBeat's response. Check network access and your manifest.")
        }
    }

    private fun find(root: String, query: TrackQuery): TrackMatcher.Scored? {
        val isrc = query.isrc?.trim()?.takeIf { it.isNotEmpty() }
        if (isrc != null) {
            val exact = get("$root/resolve-isrc?isrc=${encode(isrc)}")?.song()
            if (exact != null && exact.isrc.equals(isrc, true)) return TrackMatcher.Scored(exact, 1f)
        }
        val terms = "${query.title} ${query.artists.firstOrNull().orEmpty()}".trim()
        if (terms.isEmpty()) return null
        val result = get("$root/search?q=${encode(terms)}&limit=10") ?: return null
        val songs = result.getValue("tracks").jsonArray.mapNotNull { (it as? JsonObject)?.song() }
        return TrackMatcher.best(query, songs)
    }

    private class ServiceError(val reason: String) : Exception()

    private fun get(url: String): JsonObject? {
        val response = host.http(HttpRequest(url, headers = mapOf("Accept" to "application/json")))
        return when (response.code) {
            200 -> Json.parseToJsonElement(response.text).jsonObject
            204, 404 -> null
            400, 401, 403 -> throw ServiceError("NullBeat rejected the request. Check your manifest and TorBox access.")
            429 -> throw ServiceError("NullBeat rate limit reached. Try again later.")
            503 -> throw ServiceError("NullBeat may still be caching this track. Retry in 20 seconds.")
            else -> throw ServiceError("NullBeat request failed (HTTP ${response.code}).")
        }
    }
}

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.song(): CatalogTrack? {
    val id = text("id")?.takeUnless { it == "." || it == ".." } ?: return null
    return CatalogTrack(
        id, text("title") ?: return null, text("artist") ?: return null, text("album"),
        durationMs = text("duration")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).toLong() },
        isrc = text("isrc"),
    )
}
