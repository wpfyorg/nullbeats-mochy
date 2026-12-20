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
    private val module = BridgedModule.open(ModuleSide(), "music.nullbeat.mochy.NullBeatProvider").also {
        it.attach(this)
        it.onFields(mapOf("manifest" to "$root/manifest.json"))
    }

    override val storage: ModuleStorage get() = error("No storage expected")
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
