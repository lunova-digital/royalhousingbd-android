package lunovadigital.royalhousingbd

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.getSystemService
import androidx.core.graphics.ColorUtils
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

class MainActivity : ComponentActivity() {

    companion object {
        private const val HOME_URL = "https://rs.lunovadigital.net/"
        private const val HOST = "rs.lunovadigital.net"
        private const val SPLASH_MAX_MS = 4_000L

        /**
         * Runs on every page: removes the web "tap flash" so touches feel native, and
         * reports the page background colour (also when the site toggles light/dark)
         * so the system bars can blend in with the page.
         */
        private val PAGE_SCRIPT = """
            (function () {
              if (window.__rhApp) return; window.__rhApp = true;
              var s = document.createElement('style');
              s.textContent = '*{-webkit-tap-highlight-color:transparent}';
              (document.head || document.documentElement).appendChild(s);
              function report() {
                try {
                  var el = document.body || document.documentElement;
                  var c = getComputedStyle(el).backgroundColor;
                  if (!c || c === 'rgba(0, 0, 0, 0)' || c === 'transparent')
                    c = getComputedStyle(document.documentElement).backgroundColor;
                  AppBridge.setPageColor(c);
                } catch (e) {}
              }
              report();
              new MutationObserver(report).observe(document.documentElement,
                { attributes: true, attributeFilter: ['class', 'data-mode', 'data-theme', 'style'] });
              window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', report);
            })();
        """.trimIndent()
    }

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: ProgressBar
    private lateinit var errorView: View

    private val handler = Handler(Looper.getMainLooper())
    private val startedAt = SystemClock.uptimeMillis()
    private var firstContentShown = false
    private var mainFrameError = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (webView.canGoBack()) webView.goBack()
        }
    }

    private val fileChooser =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            filePathCallback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
            filePathCallback = null
        }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // Came back online while the error screen is showing: retry automatically.
            handler.post { if (errorView.isVisible) retry() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Hold the splash until the page has painted (or a timeout passes), so the
        // user never sees a blank white WebView.
        splash.setKeepOnScreenCondition {
            !firstContentShown && SystemClock.uptimeMillis() - startedAt < SPLASH_MAX_MS
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        webView = findViewById(R.id.web)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        errorView = findViewById(R.id.error)

        applyInsets()
        setupSwipe()
        setupWebView()
        findViewById<Button>(R.id.retry).setOnClickListener { retry() }
        onBackPressedDispatcher.addCallback(this, backCallback)
        getSystemService<ConnectivityManager>()?.registerDefaultNetworkCallback(networkCallback)

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(intent?.data?.takeIf(::isOwnUrl)?.toString() ?: HOME_URL)
        } else {
            firstContentShown = true
        }
    }

    // Keep content clear of the status bar, navigation bar, cutouts and keyboard,
    // while the root background (tinted to the page colour) fills behind the bars.
    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupSwipe() {
        swipe.setColorSchemeColors(getColor(R.color.gold))
        swipe.setProgressBackgroundColorSchemeColor(getColor(R.color.bg))
        swipe.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }
        swipe.setOnRefreshListener { webView.reload() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false) // target=_blank opens in place
            userAgentString = "$userAgentString RoyalHousingApp/${BuildConfig.VERSION_NAME}"
        }
        // The site ships its own dark theme; never let Chromium auto-invert it.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }

        webView.isHapticFeedbackEnabled = true
        webView.addJavascriptInterface(Bridge(), "AppBridge")
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
        webView.setDownloadListener { url, _, _, _, _ -> openExternal(Uri.parse(url)) }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (isOwnUrl(uri)) return false
            openExternal(uri)
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            mainFrameError = false
            showProgress(true)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            view.evaluateJavascript(PAGE_SCRIPT, null)
            if (!mainFrameError) markContentShown()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            swipe.isRefreshing = false
            showProgress(false)
            if (!mainFrameError) {
                view.evaluateJavascript(PAGE_SCRIPT, null)
                errorView.isVisible = false
            }
            markContentShown()
            CookieManager.getInstance().flush()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            backCallback.isEnabled = view.canGoBack()
        }

        override fun onReceivedError(
            view: WebView, request: WebResourceRequest, error: WebResourceError
        ) {
            if (!request.isForMainFrame) return
            mainFrameError = true
            showError()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Chromium renderer crashed or was killed for memory: rebuild cleanly.
            recreate()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.setProgress(newProgress, true)
            if (newProgress >= 80 && !mainFrameError) markContentShown()
        }

        override fun onShowFileChooser(
            webView: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = callback
            return try {
                fileChooser.launch(Intent.createChooser(params.createIntent(), getString(R.string.choose_file)))
                true
            } catch (e: ActivityNotFoundException) {
                filePathCallback = null
                false
            }
        }
    }

    /** Receives the page background colour from [PAGE_SCRIPT]. */
    inner class Bridge {
        @JavascriptInterface
        fun setPageColor(css: String) {
            val color = parseCssColor(css) ?: return
            runOnUiThread { tintSystemBars(color) }
        }
    }

    private fun tintSystemBars(color: Int) {
        root.setBackgroundColor(color)
        val light = ColorUtils.calculateLuminance(color) > 0.5
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    private fun parseCssColor(css: String): Int? {
        val m = Regex("""rgba?\(\s*(\d+)\D+(\d+)\D+(\d+)""").find(css) ?: return null
        val (r, g, b) = m.destructured
        return Color.rgb(r.toInt(), g.toInt(), b.toInt())
    }

    private fun markContentShown() {
        firstContentShown = true
    }

    private fun showProgress(show: Boolean) {
        if (show) {
            progress.animate().cancel()
            progress.alpha = 1f
            progress.progress = 0
            // The pull-to-refresh spinner already signals loading.
            progress.isVisible = !swipe.isRefreshing
        } else {
            progress.setProgress(100, true)
            progress.animate().alpha(0f).setStartDelay(150).setDuration(250)
                .withEndAction { progress.isVisible = false }
        }
    }

    private fun showError() {
        val online = isOnline()
        findViewById<TextView>(R.id.error_title).setText(
            if (online) R.string.error_title_generic else R.string.error_title
        )
        findViewById<TextView>(R.id.error_message).setText(
            if (online) R.string.error_message_generic else R.string.error_message
        )
        tintSystemBars(getColor(R.color.bg))
        errorView.isVisible = true
        swipe.isRefreshing = false
        showProgress(false)
        markContentShown()
    }

    private fun retry() {
        errorView.isVisible = false
        val url = webView.url
        if (url.isNullOrEmpty() || url == "about:blank") webView.loadUrl(HOME_URL) else webView.reload()
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService<ConnectivityManager>() ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isOwnUrl(uri: Uri): Boolean {
        val host = uri.host ?: return false
        return (uri.scheme == "https" || uri.scheme == "http") &&
            (host == HOST || host.endsWith(".$HOST"))
    }

    /** tel:, mailto:, WhatsApp, maps, other websites, intent:// links → the right app. */
    private fun openExternal(uri: Uri) {
        val intent = if (uri.scheme == "intent") {
            try {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } catch (e: Exception) {
                return
            }
        } else {
            Intent(Intent.ACTION_VIEW, uri)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val fallback = intent.getStringExtra("browser_fallback_url")
            if (fallback != null) {
                openExternal(Uri.parse(fallback))
            } else {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.takeIf(::isOwnUrl)?.let { webView.loadUrl(it.toString()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        getSystemService<ConnectivityManager>()?.unregisterNetworkCallback(networkCallback)
        handler.removeCallbacksAndMessages(null)
        webView.destroy()
        super.onDestroy()
    }
}
