package com.tomato.clock.ai

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelImageProbeTest {
    @Test fun classifiesResponsesConservatively() {
        assertEquals(ImageProbeStatus.SUPPORTED, ModelImageProbe.classify(200, "{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}").status)
        assertEquals(ImageProbeStatus.UNSUPPORTED, ModelImageProbe.classify(400, "{\"error\":\"image not supported\"}").status)
        assertEquals(ImageProbeStatus.UNSUPPORTED, ModelImageProbe.classify(415, "").status)
        assertEquals(ImageProbeStatus.ERROR, ModelImageProbe.classify(401, "").status)
        assertEquals(ImageProbeStatus.ERROR, ModelImageProbe.classify(500, "").status)
        assertEquals(ImageProbeStatus.ERROR, ModelImageProbe.classify(200, "{\"error\":\"bad\"}").status)
    }

    @Test fun hangingProbeTimesOutAndCancels() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val started = System.currentTimeMillis()
            val result = withTimeout(5_000L) {
                ModelImageProbe.probeImage(server.url("/").toString(), "sk-test", "m", timeoutMs = 200L)
            }
            assertEquals(ImageProbeStatus.TIMEOUT, result.status)
            assertTrue(result.detail.contains("无返回"))
            assertTrue(System.currentTimeMillis() - started < 5_000L)
        } finally {
            server.shutdown()
        }
    }
}
