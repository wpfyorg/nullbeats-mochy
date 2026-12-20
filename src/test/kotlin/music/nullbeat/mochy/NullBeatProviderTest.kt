package music.nullbeat.mochy

import com.mochyy.mochymusic.module.*
import com.mochyy.mochymusic.module.bridge.BridgedModule
import com.mochyy.mochymusic.module.bridge.ModuleSide
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NullBeatProviderTest : ModuleHost {
    private val root = "https://nullbeat.thevolecitor.qzz.io/fake_token"
    private val query = TrackQuery("A & B", listOf("Zoë"), isrc = "USABC2400001")
    private val recording = """{"id":"123:456","title":"A & B","artist":"Zoë","duration":125,"isrc":"USABC2400001"}"""
    private val requests = mutableListOf<String>()
    private val responses = ArrayDeque<HttpResponse>()
    override val storage = object : ModuleStorage {
        private val data = mutableMapOf<String, String>()
        override fun get(key: String) = data[key]
        override fun set(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
    }

    private fun open() = BridgedModule.open(ModuleSide(), "music.nullbeat.mochy.NullBeatProvider").also { it.attach(this) }
    private val module = open().also { it.onFields(mapOf("manifest" to "$root/manifest.json")) }

    override val folder get() = File(".")
    override fun log(message: String) = error("No logging expected")
    override fun http(request: HttpRequest): HttpResponse {
        requests += request.url
        return responses.removeFirst()
    }

    private fun reply(body: String, status: Int = 200) {
        responses.add(HttpResponse(status, body.toByteArray()))
    }

    @Test fun resolvesIsrcThroughMochyBridge() = runBlocking {
        assertEquals("nullbeat.source", module.info.id)
        assertEquals("manifest", module.fields.single().id)
        reply(recording)
        reply("""{"url":"https://cdn.example/track.flac","format":"flac","quality":"HiFi","headers":{"Referer":"https://example.org/"}}""")
        val stream = (module.resolve(query, emptyMap()) as ResolveResult.Found).stream
        assertEquals(listOf("$root/resolve-isrc?isrc=USABC2400001", "$root/stream/123:456"), requests)
        assertEquals(125000L, stream.matched.durationMs)
        assertEquals("FLAC", stream.codec)
        assertEquals("HiFi", stream.qualityLabel)
        assertEquals("https://example.org/", stream.headers["Referer"])
    }

    @Test fun missingIsrcFallsBackToRankedSearch() = runBlocking {
        reply("", 404)
        reply("""{"tracks":[{"id":"wrong","title":"Unrelated","artist":"Other"},$recording]}""")
        reply("""{"url":"https://cdn.example/index.m3u8?x=1"}""")
        val stream = (module.resolve(query, emptyMap()) as ResolveResult.Found).stream
        assertEquals("$root/search?q=A%20%26%20B%20Zo%C3%AB&limit=10", requests[1])
        assertEquals("123:456", stream.matched.id)
        assertEquals(StreamFormat.Hls, stream.format)
    }

    @Test fun sandboxReattachRestoresConfigurationUnlessCleared() = runBlocking {
        // Mochy reattaches the host without replaying onFields after restarting its sandbox.
        val reopened = open()
        reply("""{"tracks":[{"id":"test","title":"Aarzu","artist":"Noor, KHAN, Madhurxo","duration":188}]}""")
        reply("""{"url":"https://cdn.example/song.flac","format":"flac"}""")
        val track = TrackQuery("Aarzu", listOf("Noor", "Khan", "Madhurxo"), durationMs = 188000L)
        assertTrue(reopened.resolve(track, emptyMap()) is ResolveResult.Found)
        assertEquals("$root/stream/test", requests.last())

        reopened.onFields(mapOf("manifest" to ""))
        assertTrue(open().resolve(track, emptyMap()) is ResolveResult.Unavailable)
        assertEquals(2, requests.size)
    }

    @Test fun ignoresUnrelatedResults() = runBlocking {
        reply("""{"tracks":[null,{}, {"id":"x","title":"Another Song","artist":"Someone"}]}""")
        assertTrue(module.resolve(query.copy(isrc = null), emptyMap()) is ResolveResult.NotFound)
        assertEquals(1, requests.size)
    }

    @Test fun rejectsOtherOriginsAndClearsOldConfiguration() = runBlocking {
        module.onFields(mapOf("manifest" to "https://nullbeat.thevolecitor.qzz.io.evil.example/fake_token/manifest.json"))
        assertTrue(module.resolve(query, emptyMap()) is ResolveResult.Unavailable)
        assertTrue(requests.isEmpty())
    }

    @Test fun failuresDoNotExposeLinksOrResponseBodies() = runBlocking {
        for (status in listOf(401, 429, 503, 200)) {
            reply(recording)
            reply("$root/private", status)
            val steps = mutableListOf<DiagnosticStep>()
            val failure = module.diagnose(query, emptyMap(), steps::add) as ResolveResult.Unavailable
            assertFalse(failure.reason.contains("fake_token"))
            assertFalse(steps.single().detail.contains("fake_token"))
        }
    }
}
