package dev.xkaper.tagalong.core.analytics

import com.posthog.PostHogEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScrubTest {
    private fun event(name: String, vararg p: Pair<String, Any>) = PostHogEvent(name, "random", mutableMapOf(*p))

    @Test fun `only listed events leave the phone`() {
        for (name in listOf("\$screen", "tag_job", "\$exception", "Application Opened")) assertNotNull(name, Scrub.clean(event(name)))
        for (name in listOf("Deep Link Opened", "\$autocapture", "\$snapshot", "\$identify", "anything")) assertNull(name, Scrub.clean(event(name)))
    }

    @Test fun `other properties are dropped and location is off`() {
        val out = Scrub.clean(event("\$screen", "\$screen_name" to "Tag", "\$network_carrier" to "Carrier", "\$timezone" to "Asia/Kolkata", "\$device_name" to "Someone's phone", "url" to "https://example.com/secret", "\$set" to mapOf("a" to "b")))!!
        assertEquals(mapOf("\$screen_name" to "Tag", "\$geoip_disable" to true), out.properties!!.toMap())
    }

    @Test fun `a crash keeps its type and place but not its message`() {
        val frames = mapOf("frames" to listOf(mapOf("module" to "a.b", "function" to "c", "lineno" to 7)))
        val list = listOf(
            mapOf("type" to "JsonDecodingException", "value" to "JSON input: my Wi-Fi password", "stacktrace" to frames),
            mapOf("type" to "IllegalStateException", "value" to "tag says hello"),
        )
        val out = Scrub.clean(event("\$exception", "\$exception_list" to list, "\$exception_level" to "fatal", "\$exception_steps" to listOf("hello")))!!.properties!!
        assertEquals(listOf(mapOf("type" to "JsonDecodingException", "stacktrace" to frames), mapOf("type" to "IllegalStateException")), out["\$exception_list"])
        assertEquals("fatal", out["\$exception_level"])
        assertFalse(out.toString().contains("password") || out.toString().contains("hello"))
    }
}
