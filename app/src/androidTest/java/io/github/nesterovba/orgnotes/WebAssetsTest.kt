package io.github.nesterovba.orgnotes

import android.net.Uri
import android.os.SystemClock
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import io.github.nesterovba.orgnotes.ui.MainActivity
import io.github.nesterovba.orgnotes.web.parseBridgeMessage
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class WebAssetsTest {
    @Test
    fun t012_rejectsMalformedControlMessages() {
        for (invalid in listOf(
            "", "{", "[]", "true", "{'type':'ready'}", """{"type":"ready"}{}""",
            """{"version":"1"}""", """{"version":1,"version":1}""",
            """{"editorRevision":"1"}""", """{"editorRevision":true}""",
            """{"type":null}""", """{"type":false}""", """{"type":{}}""", " ".repeat(513),
        )) assertNull(invalid, parseBridgeMessage(invalid))
        assertEquals(mapOf("version" to "1", "type" to "ready"),
            parseBridgeMessage("""{"version":1,"type":"ready"}"""))
    }

    @Test
    fun p005_webMessageListenerRoundTripsUnicodeAtLocalOrigin() {
        val origin = "https://appassets.androidplatform.net"
        val request = "Org 😀 — Кириллица — 日本語\n"
        val received = LinkedBlockingQueue<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals("true", waitForJavaScript(scenario, "document.querySelector('h1') !== null"))
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                assertTrue(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                WebViewCompat.addWebMessageListener(web, "orgNotesProbe", setOf(origin)) {
                        _, message, sourceOrigin, isMainFrame, reply ->
                    if (sourceOrigin == Uri.parse(origin) && isMainFrame) {
                        received.offer(message.data.orEmpty())
                        reply.postMessage(request)
                    }
                }
                web.reload()
            }
            val quoted = JSONObject.quote(request)
            assertEquals("true", waitForJavaScript(scenario, """
                (() => {
                    if (!window.orgNotesProbe || !document.querySelector("h1")) return false;
                    if (!window.probeStarted) {
                        window.probeStarted = true;
                        window.orgNotesProbe.onmessage = event => window.probeReply = event.data;
                        window.orgNotesProbe.postMessage($quoted);
                    }
                    return window.probeReply === $quoted;
                })()
            """.trimIndent()))
            assertEquals(request, received.poll(2, TimeUnit.SECONDS))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun keepsActivityRunningWhenRendererStops() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals("true", waitForJavaScript(scenario, "document.querySelector('h1') !== null"))
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                assertTrue("The renderer should be running", web.webViewRenderProcess?.terminate() == true)
            }

            val deadline = SystemClock.elapsedRealtime() + 10_000
            while (SystemClock.elapsedRealtime() < deadline) {
                var removed = false
                scenario.onActivity { activity ->
                    removed = activity.findViewById<WebView>(R.id.frontend_webview) == null
                }
                if (removed) {
                    assertEquals(Lifecycle.State.RESUMED, scenario.state)
                    return@use
                }
                SystemClock.sleep(100)
            }
            throw AssertionError("The stopped WebView was not removed")
        }
    }

    // T-003
    @Test
    fun loadsProductionBundleAndMathFontOffline() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                assertTrue(web.settings.blockNetworkLoads)
            }

            val startFontProbe = """
                (() => {
                    if (document.querySelector("h1")?.textContent !== "Org Notes") return false;
                    if (document.querySelector("nav") || document.querySelector('section:not([hidden])')) return false;
                    if (location.href !== "https://appassets.androidplatform.net/assets/web/index.html") return false;
                    if (getComputedStyle(document.body).marginTop !== "0px") return false;
                    document.fonts.load('16px KaTeX_Main')
                        .then(faces => window.mathFontLoaded = faces.length > 0 && faces[0].status === "loaded");
                    return true;
                })()
            """.trimIndent()
            assertEquals("Production document and CSS", "true", waitForJavaScript(scenario, startFontProbe))
            assertEquals(
                "KaTeX font must come from the packaged bundle",
                "true",
                waitForJavaScript(scenario, """
                    window.mathFontLoaded === true && performance.getEntriesByType("resource")
                        .some(entry => entry.name.startsWith(location.origin + "/assets/web/assets/KaTeX_Main-Regular")
                            && entry.name.endsWith(".woff2"))
                """.trimIndent()),
            )
        }
    }

    private fun waitForJavaScript(scenario: ActivityScenario<MainActivity>, script: String): String? {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        val responses = LinkedBlockingQueue<String>()
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { activity ->
                activity.findViewById<WebView>(R.id.frontend_webview)
                    .evaluateJavascript(script) { result -> responses.offer(result) }
            }
            if (responses.poll(2, TimeUnit.SECONDS) == "true") return "true"
            SystemClock.sleep(100)
        }
        return null
    }
}
