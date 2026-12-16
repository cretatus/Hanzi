package ru.kuzmin.hanzi

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import androidx.activity.compose.setContent
import ru.kuzmin.hanzi.ui.theme.HanziTheme

class DeepSeekPrototypeUiInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<DeepSeekActivity>()

    /** No server/account: verify the actual browser screen with an arbitrary exercise payload. */
    @Test fun exerciseRequestOnlyFillsAndNeverSendsOrReplacesDraft() {
        val request = "Объясни упражнение: 我想喝茶。\nОтвет ученика: \"想我喝茶\". Символы: ' \\ </script>"
        val html = """<html><body><div><textarea oninput="document.querySelector('button').disabled=false"></textarea>
            <button aria-label="Send" disabled onclick="window.sent=document.querySelector('textarea').value;window.clicks=(window.clicks||0)+1;document.querySelector('textarea').value='';">Send</button>
            </div></body></html>"""
        lateinit var web: WebView
        var closed = false
        rule.runOnUiThread { rule.activity.setContent { HanziTheme {
            DeepSeekBrowser(onClose = { closed = true }, request = request, loadInitialPage = {
                web = it
                it.loadDataWithBaseURL(DEEPSEEK_URL, html, "text/html", "UTF-8", null)
            })
        } } }
        rule.waitForIdle()
        fun evaluate(script: String): String {
            val latch = CountDownLatch(1)
            var result = ""
            rule.runOnUiThread { web.evaluateJavascript(script) { result = it; latch.countDown() } }
            check(latch.await(3, TimeUnit.SECONDS))
            return JSONTokener(result).nextValue().toString()
        }
        rule.waitUntil(15_000) { evaluate("document.querySelector('textarea').value") == request }
        assertEquals("0", evaluate("String(window.clicks||0)"))
        rule.onAllNodesWithTag("deepseek.status").assertCountEquals(0)
        rule.onAllNodesWithTag("deepseek.copy").assertCountEquals(0)
        rule.onNodeWithTag("deepseek.tools").performClick()
        rule.onNodeWithTag("deepseek.probe").assertIsEnabled().performClick()
        evaluate("document.querySelector('textarea').value='Мой черновик'; 'ok'")
        assertEquals("draft-present", evaluate(deepSeekProbeScript(false, request)))
        assertEquals("Мой черновик", evaluate("document.querySelector('textarea').value"))
        rule.onNodeWithTag("deepseek.copy").performClick()
        assertEquals("0", evaluate("String(window.clicks||0)"))
        assertTrue(isDeepSeekChatUrl("https://chat.deepseek.com/a/chat/s/test"))
        assertFalse(isDeepSeekChatUrl("https://example.com/a/chat/s/test"))
        rule.onNodeWithTag("deepseek.close").performClick()
        rule.runOnIdle { assertTrue(closed) }
    }

    @Test fun liveEmbeddedSignInPageShowsVisibleFields() {
        lateinit var web: WebView
        fun find(view: View): WebView? = if (view is WebView) view else
            (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        rule.runOnUiThread { web = checkNotNull(find(rule.activity.window.decorView)) }
        val latest = AtomicReference("")
        try {
            rule.waitUntil(30_000) {
                rule.runOnUiThread { web.evaluateJavascript("""
                    JSON.stringify({url:location.href,ready:document.readyState,
                    fields:Array.from(document.querySelectorAll('input,textarea')).filter(e=>e.type!=='hidden'&&e.getClientRects().length).length,
                    width:innerWidth,height:innerHeight,body:document.body?.childElementCount||0})
                """.trimIndent()) { raw -> latest.set((JSONTokener(raw).nextValue() as? String).orEmpty()) } }
                runCatching { org.json.JSONObject(latest.get()).optInt("fields") > 0 }.getOrDefault(false)
            }
        } catch (error: Throwable) {
            throw AssertionError("Embedded page diagnostics: ${latest.get()}; ${rule.onNodeWithTag("deepseek.page.status").fetchSemanticsNode().config}", error)
        }
    }

    /** Local HTML only: no account, credentials or real messages involved. */
    @Test fun explicitProbeOnlyFillsOnExpectedOriginWithoutReplacingDraft() {
        rule.onNodeWithTag("deepseek.close").assertIsDisplayed()
        lateinit var web: WebView
        fun find(view: View): WebView? = if (view is WebView) view else
            (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        rule.runOnUiThread { web = checkNotNull(find(rule.activity.window.decorView)) }
        fun evaluate(script: String): String {
            val done = CountDownLatch(1)
            var result = ""
            rule.runOnUiThread { web.evaluateJavascript(script) { result = it; done.countDown() } }
            check(done.await(3, TimeUnit.SECONDS))
            return JSONTokener(result).nextValue().toString()
        }
        fun load(origin: String) {
            val loaded = CountDownLatch(1)
            lateinit var originalClient: WebViewClient
            rule.runOnUiThread {
                web.stopLoading()
                originalClient = web.webViewClient
                web.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        originalClient.onPageStarted(view, url, favicon)
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        originalClient.onPageFinished(view, url)
                        if (url?.trimEnd('/') == origin.trimEnd('/')) loaded.countDown()
                    }
                }
                web.loadDataWithBaseURL(origin, """
                    <html><body><div><textarea id="prompt" oninput="setTimeout(()=>document.querySelector('.ds-button--primary').classList.remove('ds-button--disabled'),750)"></textarea>
                    <div role="button" onclick="window.wrongClick=true">Attach</div>
                    <div role="button" class="ds-button--primary ds-button--circle ds-button--disabled"
                      onclick="if(this.classList.contains('ds-button--disabled'))return;window.sent=document.querySelector('textarea').value;window.clicks=(window.clicks||0)+1;document.querySelector('textarea').value='';">
                      <svg viewBox="0 0 16 16" width="20" height="20"><path d="M8.3125 0.980206L8 15Z"/></svg>
                    </div></div>
                    </body></html>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            check(loaded.await(15, TimeUnit.SECONDS)) { "Local test page did not finish loading" }
            rule.runOnUiThread { web.webViewClient = originalClient }
            assertEquals("true", evaluate("String(!!document.querySelector('textarea'))"))
        }
        load(DEEPSEEK_URL)
        evaluate("document.querySelector('textarea').value='Мой черновик'; 'ok'")
        assertEquals("draft-present", evaluate(deepSeekProbeScript(false)))
        assertEquals("Мой черновик", evaluate("document.querySelector('textarea').value"))
        evaluate("document.querySelector('textarea').value=''; 'ok'")
        rule.onNodeWithTag("deepseek.probe").performClick()
        rule.waitUntil(10_000) { evaluate("document.querySelector('textarea').value") == DEEPSEEK_PROBE }
        assertEquals("0", evaluate("String(window.clicks||0)"))
        assertEquals("false", evaluate("String(!!window.wrongClick)"))
        rule.onNodeWithTag("deepseek.probe").assertIsEnabled()
        load("https://example.org/")
        assertEquals("wrong-origin", evaluate(deepSeekProbeScript(false)))
        assertEquals("", evaluate("document.querySelector('textarea').value"))
        rule.onNodeWithTag("deepseek.close").performClick()
    }
}
