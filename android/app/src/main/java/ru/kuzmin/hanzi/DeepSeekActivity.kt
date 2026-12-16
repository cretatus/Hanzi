package ru.kuzmin.hanzi

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.json.JSONObject
import org.json.JSONTokener
import ru.kuzmin.hanzi.ui.theme.HanziTheme

internal const val DEEPSEEK_URL = "https://chat.deepseek.com/"
internal const val DEEPSEEK_SIGN_IN_URL = "https://chat.deepseek.com/sign_in"
internal const val DEEPSEEK_REQUEST_EXTRA = "ru.kuzmin.hanzi.DEEPSEEK_REQUEST"
internal fun isDeepSeekChatUrl(url: String): Boolean = runCatching {
    val uri = Uri.parse(url)
    uri.scheme == "https" && uri.host == "chat.deepseek.com" &&
        (uri.path.orEmpty().startsWith("/a/chat/") || uri.path.orEmpty().startsWith("/chat/")) &&
        uri.userInfo == null
}.getOrDefault(false)
internal const val DEEPSEEK_PROBE = "Объясни по-русски грамматику и порядок слов в предложении 我想喝茶。 Добавь пиньинь и перевод. Это пробный запрос из приложения Hanzi."

/** Only operate on a visible composer on the intended HTTPS origin, never on login fields. */
internal fun deepSeekProbeScript(send: Boolean, request: String = DEEPSEEK_PROBE): String = """
    (function() {
      if (location.origin !== 'https://chat.deepseek.com') return 'wrong-origin';
      const e = Array.from(document.querySelectorAll('textarea,[contenteditable="true"]'))
        .find(x => x.getClientRects().length && !x.disabled && !x.readOnly);
      if (!e) return 'no-composer';
      const text = ${JSONObject.quote(request)};
      const current = e.tagName === 'TEXTAREA' ? e.value : e.textContent;
      if (current.trim() && current.trim() !== text.trim()) return 'draft-present';
      if (e.tagName === 'TEXTAREA') {
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(e,text);
      } else { e.textContent = text; }
      e.dispatchEvent(new Event('input',{bubbles:true}));
      return 'filled';
    })()
""".trimIndent()

class DeepSeekActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val request = intent.getStringExtra(DEEPSEEK_REQUEST_EXTRA)?.takeIf { it.isNotBlank() }
        setContent { HanziTheme { DeepSeekBrowser(onClose = ::finish, request = request) } }
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun DeepSeekBrowser(onClose: () -> Unit, request: String? = null,
    loadInitialPage: ((WebView) -> Unit)? = null) {
    val context = LocalContext.current
    val chatPreferences = remember { context.getSharedPreferences("deepseek_browser", android.content.Context.MODE_PRIVATE) }
    fun chatAddress() = chatPreferences.getString("chat_url", null)?.takeIf(::isDeepSeekChatUrl) ?: DEEPSEEK_URL
    fun rememberChat(url: String?) {
        if (url != null && isDeepSeekChatUrl(url)) chatPreferences.edit().putString("chat_url", url).apply()
    }
    val requestText = request ?: DEEPSEEK_PROBE
    var browser by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(false) }
    var navigation by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(if (request == null)
        "Войдите в форме DeepSeek ниже через почту/телефон. Google-вход в WebView не поддерживается. Вход во внешнем браузере сюда не переносится."
        else "Передадим только текущее упражнение. Можно вернуться назад без изменения прогресса.") }
    var pageStatus by remember { mutableStateOf("Открываем страницу входа внутри приложения…") }
    var pageAddress by remember { mutableStateOf(DEEPSEEK_SIGN_IN_URL) }
    var probeBusy by remember { mutableStateOf(false) }
    var autoHandled by rememberSaveable { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var clearLogin by remember { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) }
    fun externalBrowser() {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(chatAddress()))) }
            .onFailure { status = "Не удалось открыть браузер. Адрес: $DEEPSEEK_URL" }
    }
    fun result(raw: String): String = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty()
    fun explain(code: String) {
        status = when (code) {
            "no-composer" -> "Поле чата не найдено. Войдите в аккаунт и откройте чат. Можно скопировать запрос и вставить вручную."
            "wrong-origin" -> "Запрос можно передать только странице chat.deepseek.com."
            "draft-present" -> "В поле уже есть ваш текст — он не заменён. Отправьте или очистите его вручную."
            else -> "Страница не поддержала автоматическую вставку. Скопируйте запрос и вставьте вручную."
        }
    }
    fun sendRequest() {
        val view = browser ?: return
        if (probeBusy) return
        autoHandled = true
        probeBusy = true
        status = "Пробуем вставить запрос…"
        view.evaluateJavascript(deepSeekProbeScript(false, requestText)) { raw ->
            if (result(raw) == "filled") {
                rememberChat(view.url)
                status = "Текст вставлен. Отправьте его кнопкой на сайте, когда будете готовы."
                probeBusy = false
            } else { explain(result(raw)); probeBusy = false }
        }
    }
    LaunchedEffect(pageLoaded, navigation) {
        val view = browser
        if (request == null || !pageLoaded || autoHandled || view == null) return@LaunchedEffect
        // SPA composers may appear after onPageFinished. Never type into a login field.
        repeat(40) {
            val code = suspendCancellableCoroutine<String> { continuation ->
                view.evaluateJavascript("""
                    (function(){
                      if(location.origin !== 'https://chat.deepseek.com') return 'wrong-origin';
                      return Array.from(document.querySelectorAll('textarea,[contenteditable="true"]'))
                        .some(e=>e.getClientRects().length && !e.disabled && !e.readOnly) ? 'ready' : 'wait';
                    })()
                """.trimIndent()) { raw -> if (continuation.isActive) continuation.resume(result(raw)) }
            }
            if (code == "ready") { sendRequest(); return@LaunchedEffect }
            if (code == "wrong-origin") { autoHandled = true; explain(code); return@LaunchedEffect }
            delay(250)
        }
        autoHandled = true
        status = "Войдите в аккаунт и откройте чат, затем нажмите «Вставить запрос». Также доступно копирование."
    }
    LaunchedEffect(navigation, loading) {
        if (loading) {
            delay(20_000)
            if (loading) pageStatus = "Сайт долго не отвечает. Можно обновить страницу или закрыть окно — обучение продолжит работать."
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            browser?.apply { rememberChat(url); stopLoading(); destroy() }
        }
    }
    BackHandler { onClose() }
    Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onClose, modifier = Modifier.testTag("deepseek.close")) { Text("‹ Назад") }
            if (request == null || showTools) {
            TextButton(onClick = { browser?.loadUrl(chatAddress()) }) { Text("Обновить") }
            TextButton(onClick = { clearLogin = true }) { Text("Сброс входа") }
            }
            if (request != null) TextButton(onClick = { showTools = !showTools }, modifier = Modifier.testTag("deepseek.tools")) { Text("⋮") }
        }
        if (request == null || showTools) {
        Text(pageAddress, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp))
        Text(pageStatus, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("deepseek.page.status"))
        if (request == null) OutlinedButton(onClick = { browser?.loadUrl(DEEPSEEK_SIGN_IN_URL) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("deepseek.signin")) {
            Text("Открыть вход во встроенном браузере")
        }
        Text(status, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("deepseek.status"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                (context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("Hanzi → DeepSeek", requestText))
                status = "Запрос скопирован. Вставьте его в поле чата."
            }, modifier = Modifier.weight(1f).testTag("deepseek.copy")) { Text("Копировать") }
            OutlinedButton(onClick = ::externalBrowser, modifier = Modifier.weight(1f)) { Text("Внешний браузер") }
        }
        Button(onClick = ::sendRequest, enabled = browser != null && !loading && !probeBusy,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("deepseek.probe")) {
            Text(if (request == null) "Вставить пробный запрос" else "Вставить запрос")
        }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(modifier = Modifier.weight(1f).fillMaxWidth().imePadding(), factory = { ctx ->
            WebView(ctx).apply {
                browser = this
                layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                CookieManager.getInstance().setAcceptCookie(true)
                webViewClient = object : WebViewClient() {
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        rememberChat(url)
                    }
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val uri = request.url
                        if (uri.scheme == "https" && (uri.host == "deepseek.com" || uri.host?.endsWith(".deepseek.com") == true)) return false
                        status = "Внешний переход не открыт во встроенном окне. Для Google-входа используйте «В браузере»."
                        return true
                    }
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        probeBusy = false; loading = true; pageLoaded = false; navigation++
                        pageAddress = url.orEmpty(); pageStatus = "Загружается страница во встроенном браузере…"
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        loading = false
                        pageLoaded = true
                        CookieManager.getInstance().flush()
                        view.evaluateJavascript("JSON.stringify({ready:document.readyState,children:document.body?.childElementCount||0})") { raw ->
                            val info = runCatching { JSONObject(result(raw)) }.getOrNull()
                            if (info != null && pageStatus.startsWith("Загружается")) pageStatus =
                                if (info.optInt("children") == 0) "Сайт вернул пустую страницу. Попробуйте открыть вход кнопкой выше."
                                else "Страница загружена внутри приложения. Вход выполняется в форме сайта ниже."
                        }
                    }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) { loading = false; pageStatus = "Ошибка загрузки DeepSeek (${error.errorCode}): ${error.description}. Обучение не затронуто." }
                    }
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (request.isForMainFrame) { loading = false; pageStatus = "DeepSeek ответил ошибкой ${response.statusCode}. Можно попробовать позже." }
                    }
                }
                if (loadInitialPage != null) loadInitialPage(this)
                else loadUrl(chatAddress())
            }
        })
    } }
    if (clearLogin) AlertDialog(onDismissRequest = { clearLogin = false }, title = { Text("Удалить сохранённый вход?") },
        text = { Text("Будут удалены cookies и данные сайта во встроенном браузере. Словари и прогресс останутся без изменений.") },
        confirmButton = { TextButton(onClick = {
            clearLogin = false; browser?.stopLoading()
            CookieManager.getInstance().removeAllCookies {
                CookieManager.getInstance().flush(); WebStorage.getInstance().deleteAllData()
                chatPreferences.edit().remove("chat_url").apply()
                browser?.clearCache(true); browser?.loadUrl(DEEPSEEK_URL)
                status = "Сохранённый вход удалён."
            }
        }) { Text("Удалить вход") } },
        dismissButton = { TextButton(onClick = { clearLogin = false }) { Text("Отмена") } })
}
