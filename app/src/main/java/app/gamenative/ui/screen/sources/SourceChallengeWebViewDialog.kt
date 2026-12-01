package app.gamenative.ui.screen.sources

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.gamenative.R
import app.gamenative.sources.SourceLimits
import app.gamenative.ui.component.RingIconButton
import app.gamenative.ui.screen.cerberus.CerberusTokens
import app.gamenative.utils.redactUrlForLogging
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import timber.log.Timber

/**
 * WebView para o desafio Cloudflare da fonte. UA de Chrome + cookies de
 * terceiros + suporte a janelas (Turnstile/challenge). A captura do JSON é
 * feita no contexto da página, em chunks, sem OkHttp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceChallengeWebViewDialog(
    url: String,
    cacheDir: File,
    onDismissRequest: () -> Unit,
    onCaptured: (File) -> Unit,
    maxDocumentBytes: Long = SourceLimits.DEFAULT_MAX_BYTES,
) {
    val context = LocalContext.current
    val titleDefault = stringResource(R.string.sources_challenge_title)
    val capturingLabel = stringResource(R.string.sources_challenge_capturing)
    var topBarTitle by remember { mutableStateOf(titleDefault) }
    var capturing by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = if (capturing) capturingLabel else topBarTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        RingIconButton(
                            onClick = onDismissRequest,
                            content = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.close),
                                )
                            },
                        )
                    },
                    actions = {
                        RingIconButton(
                            onClick = {
                                val parsed = Uri.parse(url)
                                runCatching {
                                    CustomTabsIntent.Builder().build().launchUrl(context, parsed)
                                }.recoverCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, parsed))
                                }
                            },
                            content = {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInBrowser,
                                    contentDescription = stringResource(R.string.sources_challenge_open_browser),
                                )
                            },
                        )
                    },
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            ) {
                if (loadProgress in 0f..<1f || capturing) {
                    LinearProgressIndicator(
                        progress = { if (capturing) 0f else loadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = CerberusTokens.accentBright,
                        trackColor = CerberusTokens.bgSurfaceHigh,
                    )
                }
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { ctx ->
                        SourceChallengeWebView(
                            context = ctx,
                            sourceUrl = url,
                            cacheDir = cacheDir,
                            maxDocumentBytes = maxDocumentBytes,
                            onCapturingChanged = { capturing = it },
                            onTitle = { pageTitle ->
                                if (pageTitle.isNotBlank()) topBarTitle = pageTitle
                            },
                            onProgress = { loadProgress = it / 100f },
                            onCaptured = onCaptured,
                        )
                    },
                    onRelease = { view -> view.shutdown() },
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private class SourceChallengeWebView(
    context: android.content.Context,
    private val sourceUrl: String,
    private val cacheDir: File,
    private val maxDocumentBytes: Long,
    private val onCapturingChanged: (Boolean) -> Unit,
    private val onTitle: (String) -> Unit,
    private val onProgress: (Int) -> Unit,
    private val onCaptured: (File) -> Unit,
) : WebView(context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val finished = AtomicBoolean(false)
    private val capturing = AtomicBoolean(false)
    private val attemptInFlight = AtomicBoolean(false)
    private val bridge = CaptureBridge()
    private var output: FileOutputStream? = null
    private var dest: File? = null
    private var written = 0L
    private var sawJsonStart = false
    private val retryCapture = object : Runnable {
        override fun run() {
            if (finished.get()) return
            attemptCapture()
            mainHandler.postDelayed(this, RETRY_INTERVAL_MS)
        }
    }

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setBackgroundColor(Color.WHITE)
        applyChallengeSettings(settings)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        addJavascriptInterface(bridge, BRIDGE_NAME)
        webViewClient = ChallengeClient(host = this)
        webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                title?.let(onTitle)
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }

            /**
             * Sem isto o Turnstile/challenge da Cloudflare abre “janela” e o
             * WebView fica em branco mesmo com UA de Chrome.
             */
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val transport = resultMsg?.obj as? WebViewTransport ?: return false
                val parent = view ?: this@SourceChallengeWebView
                val child = WebView(parent.context).apply {
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                    setBackgroundColor(Color.WHITE)
                    applyChallengeSettings(settings)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            v: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val next = request?.url?.toString() ?: return false
                            // Traz o desafio de volta à WebView principal.
                            parent.loadUrl(next)
                            return true
                        }
                    }
                }
                transport.webView = child
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                window?.destroy()
            }
        }
        cacheDir.mkdirs()
        // Não revalidar SourceUrlPolicy aqui: a fonte já chegou a HTTP 403 nesta URL.
        // Revalidar DNS no dialog já deixou ecrã branco sem loadUrl.
        Timber.d("Loading source challenge URL: ${redactUrlForLogging(sourceUrl)}")
        loadUrl(sourceUrl)
        mainHandler.postDelayed(retryCapture, FIRST_CAPTURE_DELAY_MS)
    }

    fun shutdown() {
        finished.set(true)
        mainHandler.removeCallbacksAndMessages(null)
        stopLoading()
        removeJavascriptInterface(BRIDGE_NAME)
        webChromeClient = WebChromeClient()
        webViewClient = WebViewClient()
        abortCapture(deleteFile = true)
        removeAllViews()
        destroy()
    }

    private fun scheduleCaptureAttempt() {
        if (finished.get() || capturing.get() || attemptInFlight.get()) return
        mainHandler.postDelayed({ attemptCapture() }, CAPTURE_DELAY_MS)
    }

    private fun attemptCapture() {
        if (finished.get() || capturing.get()) return
        if (!attemptInFlight.compareAndSet(false, true)) return
        val quotedUrl = JSONObject.quote(sourceUrl)
        val script = """
            (async function() {
              var bridge = window.$BRIDGE_NAME;
              if (!bridge) return;
              function looksLikeJson(text) {
                var t = (text || '').replace(/^\uFEFF/, '').trim();
                return t.charAt(0) === '{' || t.charAt(0) === '[';
              }
              try {
                var bodyText = '';
                try {
                  bodyText = (document.body && (document.body.innerText || document.body.textContent)) || '';
                } catch (ignored) {}
                if (looksLikeJson(bodyText)) {
                  bridge.onCaptureStart();
                  var CHUNK = $CHUNK_CHARS;
                  for (var i = 0; i < bodyText.length; i += CHUNK) {
                    bridge.onChunk(bodyText.substring(i, Math.min(i + CHUNK, bodyText.length)));
                  }
                  bridge.onDone();
                  return;
                }
                var res = await fetch($quotedUrl, { credentials: 'include', cache: 'no-store' });
                if (!res.ok) { bridge.onFail('http-' + res.status); return; }
                if (!res.body || !res.body.getReader) {
                  var full = await res.text();
                  if (!looksLikeJson(full)) { bridge.onFail('not-json'); return; }
                  bridge.onCaptureStart();
                  var step = $CHUNK_CHARS;
                  for (var j = 0; j < full.length; j += step) {
                    bridge.onChunk(full.substring(j, Math.min(j + step, full.length)));
                  }
                  bridge.onDone();
                  return;
                }
                var reader = res.body.getReader();
                var decoder = new TextDecoder('utf-8');
                var pending = '';
                var started = false;
                while (true) {
                  var result = await reader.read();
                  if (result.done) break;
                  var piece = decoder.decode(result.value, { stream: true });
                  if (!started) {
                    pending += piece;
                    var trimmed = pending.replace(/^\uFEFF/, '').replace(/^\s+/, '');
                    if (trimmed.length === 0) continue;
                    if (trimmed.charAt(0) !== '{' && trimmed.charAt(0) !== '[') {
                      bridge.onFail('not-json'); return;
                    }
                    started = true;
                    bridge.onCaptureStart();
                    bridge.onChunk(pending);
                    pending = '';
                  } else if (piece.length > 0) {
                    bridge.onChunk(piece);
                  }
                }
                var tail = decoder.decode();
                if (!started) {
                  pending += tail;
                  if (!looksLikeJson(pending)) {
                    bridge.onFail(pending.length === 0 ? 'empty' : 'not-json');
                    return;
                  }
                  bridge.onCaptureStart();
                  bridge.onChunk(pending);
                } else if (tail.length > 0) {
                  bridge.onChunk(tail);
                }
                bridge.onDone();
              } catch (error) {
                bridge.onFail(String(error));
              }
            })();
        """.trimIndent()
        evaluateJavascript(script, null)
    }

    private fun beginCapture() {
        if (!capturing.compareAndSet(false, true)) return
        abortCapture(deleteFile = true)
        try {
            val file = File.createTempFile("cerberus-source-wv-", ".json", cacheDir)
            dest = file
            output = FileOutputStream(file)
            written = 0L
            sawJsonStart = false
            mainHandler.post { onCapturingChanged(true) }
        } catch (error: Exception) {
            capturing.set(false)
            attemptInFlight.set(false)
            mainHandler.post { onCapturingChanged(false) }
            Timber.w(error, "Failed to open capture file")
        }
    }

    private fun writeChunk(chunk: String) {
        if (!capturing.get() || finished.get()) return
        val stream = output ?: return
        try {
            val bytes = chunk.toByteArray(StandardCharsets.UTF_8)
            written += bytes.size
            if (written > maxDocumentBytes) {
                failCapture("too-large")
                return
            }
            if (!sawJsonStart) {
                val trimmed = chunk.replace("\uFEFF", "").trimStart()
                if (trimmed.isEmpty()) return
                val first = trimmed.first()
                if (first != '{' && first != '[') {
                    failCapture("not-json")
                    return
                }
                sawJsonStart = true
            }
            stream.write(bytes)
        } catch (error: Exception) {
            failCapture("write-failed")
            Timber.w(error, "Capture write failed")
        }
    }

    private fun completeCapture() {
        if (!capturing.get() || finished.get()) return
        val file = dest
        try {
            output?.flush()
            output?.close()
            output = null
            if (file == null || !file.exists() || file.length() == 0L || !sawJsonStart) {
                failCapture("empty")
                return
            }
            capturing.set(false)
            attemptInFlight.set(false)
            finished.set(true)
            dest = null
            mainHandler.post {
                onCapturingChanged(false)
                onCaptured(file)
            }
        } catch (error: Exception) {
            failCapture("close-failed")
            Timber.w(error, "Capture close failed")
        }
    }

    private fun failCapture(reason: String) {
        abortCapture(deleteFile = true)
        capturing.set(false)
        attemptInFlight.set(false)
        mainHandler.post { onCapturingChanged(false) }
        Timber.d("Source challenge capture soft-fail: %s", reason)
    }

    private fun abortCapture(deleteFile: Boolean) {
        try {
            output?.close()
        } catch (_: Exception) {
        }
        output = null
        val file = dest
        dest = null
        written = 0L
        sawJsonStart = false
        if (deleteFile) file?.delete()
    }

    private inner class ChallengeClient(
        private val host: SourceChallengeWebView,
    ) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            Timber.d("Source challenge page finished: ${redactUrlForLogging(url)}")
            host.scheduleCaptureAttempt()
        }
    }

    private inner class CaptureBridge {
        @JavascriptInterface
        fun onCaptureStart() {
            mainHandler.post { beginCapture() }
        }

        @JavascriptInterface
        fun onChunk(chunk: String?) {
            if (chunk.isNullOrEmpty()) return
            mainHandler.post { writeChunk(chunk) }
        }

        @JavascriptInterface
        fun onDone() {
            mainHandler.post { completeCapture() }
        }

        @JavascriptInterface
        fun onFail(reason: String?) {
            mainHandler.post { failCapture(reason ?: "failed") }
        }
    }

    companion object {
        private const val BRIDGE_NAME = "CerberusSourceCapture"
        private const val CHUNK_CHARS = 65536
        private const val CAPTURE_DELAY_MS = 1500L
        private const val FIRST_CAPTURE_DELAY_MS = 5000L
        private const val RETRY_INTERVAL_MS = 5000L
        private const val CHROME_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun applyChallengeSettings(settings: WebSettings) {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportZoom(true)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = CHROME_MOBILE_UA
        }
    }
}
