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
import androidx.core.view.updateLayoutParams
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    companion object {
        private const val HOME_URL = "https://rs.lunovadigital.net/"
        private const val HOST = "rs.lunovadigital.net"
        private const val SPLASH_MAX_MS = 4_000L
        // With a VPN up, "offline" requests hang instead of failing fast; give up after this.
        private const val STALL_TIMEOUT_MS = 20_000L

        /**
         * Runs on every page: removes the web "tap flash" so touches feel native, and
         * reports the colours showing at the top and bottom edges of the viewport
         * (re-sampled on scroll, resize and light/dark switches) so the system bars
         * blend into whatever header / bottom nav the page is showing.
         */
        private val PAGE_SCRIPT = """
            (function () {
              if (window.__rhApp) return; window.__rhApp = true;
              var s = document.createElement('style');
              s.textContent = '*{-webkit-tap-highlight-color:transparent}';
              (document.head || document.documentElement).appendChild(s);
              function opaqueBg(el) {
                for (; el && el.nodeType === 1; el = el.parentElement) {
                  var c = getComputedStyle(el).backgroundColor;
                  var m = c && c.match(/[\d.]+/g);
                  if (m && (m.length < 4 || +m[3] > 0.9)) return c;
                }
                return getComputedStyle(document.body || document.documentElement).backgroundColor;
              }
              var queued = false, last = '';
              function report() {
                queued = false;
                try {
                  var x = innerWidth / 2;
                  var top = opaqueBg(document.elementFromPoint(x, 1));
                  var bottom = opaqueBg(document.elementFromPoint(x, innerHeight - 2));
                  if (top + bottom !== last) { last = top + bottom; AppBridge.setBarColors(top, bottom); }
                } catch (e) {}
              }
              function schedule() { if (!queued) { queued = true; requestAnimationFrame(report); } }
              report();
              addEventListener('scroll', schedule, { passive: true, capture: true });
              addEventListener('resize', schedule);
              addEventListener('load', schedule);
              new MutationObserver(schedule).observe(document.documentElement,
                { attributes: true, attributeFilter: ['class', 'data-mode', 'data-theme', 'style'] });
              matchMedia('(prefers-color-scheme: dark)').addEventListener('change', schedule);
              setTimeout(schedule, 600);
            })();
        """.trimIndent()
    }

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var statusScrim: View
    private lateinit var navScrim: View
    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: ProgressBar
    private lateinit var errorView: View

    private val handler = Handler(Looper.getMainLooper())
    private val startedAt = SystemClock.uptimeMillis()
    private var firstContentShown = false
    private var mainFrameError = false
    private var loading = false
    /** Where the in-flight navigation is heading, so a retry goes there (not the old page). */
    private var pendingUrl: String? = null
    private val stallTimeout = Runnable {
        webView.stopLoading()
        mainFrameError = true
        showError()
    }
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    /** First real page to load after the cold-start skeleton shell; null once it has loaded. */
    private var coldStartTarget: String? = null
    private var shellShown = false

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (!canGoBackInApp()) {
                isEnabled = false
                return onBackPressedDispatcher.onBackPressed()
            }
            val history = webView.copyBackForwardList()
            val previous = history.getItemAtIndex(history.currentIndex - 1)?.url ?: return
            // Slide the previous page's skeleton in right away; the real page fills it.
            // goBackOrForward(-1), not goBack(): goBack() may skip entries Chromium deems
            // "skippable" (no user gesture), landing somewhere other than the skeleton
            // we drew, or on the cold-start shell.
            showSkeleton(previous, "back") { webView.goBackOrForward(-1) }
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
        // Came back online while the error screen is showing: retry automatically.
        override fun onAvailable(network: Network) = retryIfStuck()

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) retryIfStuck()
        }

        private fun retryIfStuck() {
            handler.post { if (errorView.isVisible && !loading) retry() }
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
            // The site is light unless the user picks dark on the site itself (it ignores
            // the system setting), so start light; the bars then follow the page.
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        content = findViewById(R.id.content)
        statusScrim = findViewById(R.id.status_scrim)
        navScrim = findViewById(R.id.nav_scrim)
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
            loadShell(intent?.data?.takeIf(::isOwnUrl)?.toString() ?: HOME_URL)
        } else {
            firstContentShown = true
        }
    }

    // Keep content clear of the status bar, navigation bar, cutouts and keyboard,
    // while the scrims (tinted to the page's edge colours) fill behind the bars.
    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            content.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            statusScrim.updateLayoutParams { height = bars.top }
            navScrim.updateLayoutParams { height = bars.bottom }
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupSwipe() {
        swipe.setColorSchemeColors(getColor(R.color.gold))
        swipe.setProgressBackgroundColorSchemeColor(getColor(R.color.bg))
        swipe.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }
        swipe.setOnRefreshListener {
            navigationStarted()
            webView.reload()
        }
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

        // Page transitions and skeletons must be in place before each page's first render.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            for (script in listOf(R.raw.page_transitions, R.raw.skeleton)) {
                WebViewCompat.addDocumentStartJavaScript(webView, rawText(script), setOf("https://$HOST"))
            }
        }

        webView.isHapticFeedbackEnabled = true
        webView.addJavascriptInterface(Bridge(), "AppBridge")
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
        webView.setDownloadListener { url, _, _, _, _ ->
            hideSkeleton() // the navigation turned into a download; the page stays
            openExternal(Uri.parse(url))
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            if (isOwnUrl(uri)) {
                if (request.isForMainFrame) {
                    pendingUrl = uri.toString()
                    navigationStarted()
                }
                return false
            }
            openExternal(uri)
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            navigationStarted()
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            view.evaluateJavascript(PAGE_SCRIPT, null)
            if (inShell()) return // the shell reports when it has painted (Bridge.shellReady)
            handler.removeCallbacks(stallTimeout)
            if (!mainFrameError) pendingUrl = null
            if (!mainFrameError) markContentShown()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            loading = false
            handler.removeCallbacks(stallTimeout)
            swipe.isRefreshing = false
            showProgress(false)
            if (!mainFrameError) {
                view.evaluateJavascript(PAGE_SCRIPT, null)
                errorView.isVisible = false
            }
            markContentShown()
            CookieManager.getInstance().flush()

            val target = coldStartTarget ?: return
            if (!shellShown) {
                // The skeleton shell is on screen; now fetch the real page behind it.
                shellShown = true
                load(target)
            } else if (!mainFrameError) {
                coldStartTarget = null // first real page is in
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            backCallback.isEnabled = canGoBackInApp()
        }

        override fun onReceivedError(
            view: WebView, request: WebResourceRequest, error: WebResourceError
        ) {
            if (!request.isForMainFrame) return
            handler.removeCallbacks(stallTimeout)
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
            if (newProgress < 100 && !progress.isVisible && !swipe.isRefreshing) showProgress(true)
            progress.setProgress(newProgress, true)
            if (newProgress >= 80 && !mainFrameError && !inShell()) markContentShown()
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

    /** Receives the page's edge colours from [PAGE_SCRIPT]. */
    inner class Bridge {
        @JavascriptInterface
        fun setBarColors(top: String, bottom: String) {
            val topColor = parseCssColor(top) ?: return
            val bottomColor = parseCssColor(bottom) ?: topColor
            runOnUiThread { if (!errorView.isVisible) tintSystemBars(topColor, bottomColor) }
        }

        /** The cold-start shell has painted its skeleton: the splash can go. */
        @JavascriptInterface
        fun shellReady() {
            runOnUiThread { markContentShown() }
        }
    }

    private fun tintSystemBars(top: Int, bottom: Int = top) {
        statusScrim.setBackgroundColor(top)
        navScrim.setBackgroundColor(bottom)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = ColorUtils.calculateLuminance(top) > 0.5
            isAppearanceLightNavigationBars = ColorUtils.calculateLuminance(bottom) > 0.5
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

    /**
     * WebView only calls onPageStarted once the response arrives, so loading feedback
     * starts here instead: as soon as we (or the page) kick off a main-frame navigation.
     */
    private fun navigationStarted() {
        loading = true
        mainFrameError = false
        showProgress(true)
        handler.removeCallbacks(stallTimeout)
        handler.postDelayed(stallTimeout, STALL_TIMEOUT_MS)
    }

    private fun load(url: String) {
        pendingUrl = url
        navigationStarted()
        webView.loadUrl(url)
    }

    /**
     * Cold start: show a local page with the target page's skeleton (plus skeleton
     * header and tab bar) instantly, then load the real page behind it. It uses the
     * site's origin so it can read the site's saved light/dark choice.
     */
    private fun loadShell(target: String) {
        coldStartTarget = target
        shellShown = false
        val html = rawText(R.raw.shell)
            .replace("/*SKELETON_JS*/", rawText(R.raw.skeleton))
            .replace("/*TARGET_URL*/", JSONObject.quote(target))
        webView.loadDataWithBaseURL(HOME_URL, html, "text/html", "utf-8", null)
    }

    /**
     * Back stays in the app only while there is a real page behind, never the shell.
     * (WebView applies clearHistory() lazily at the *next* navigation, wiping the page
     * we came from too, so the shell entry is skipped here instead.)
     */
    private fun canGoBackInApp(): Boolean {
        val history = webView.copyBackForwardList()
        val first = if (history.size > 0 && history.getItemAtIndex(0).url.startsWith("data:")) 1 else 0
        return history.currentIndex > first
    }

    /** Lays [url]'s skeleton over the current page (see res/raw/skeleton.js), then runs [then]. */
    private fun showSkeleton(url: String, motion: String, then: () -> Unit) {
        webView.evaluateJavascript(
            "window.__rhSkeleton && __rhSkeleton.show(${JSONObject.quote(url)}, '$motion')"
        ) { then() }
    }

    private fun hideSkeleton() {
        webView.evaluateJavascript("window.__rhSkeleton && __rhSkeleton.hide()", null)
    }

    /** True while the cold-start shell itself is loading (before the real page is requested). */
    private fun inShell() = coldStartTarget != null && !shellShown

    private fun rawText(id: Int) = resources.openRawResource(id).bufferedReader().use { it.readText() }

    private fun showProgress(show: Boolean) {
        if (show) {
            if (progress.isVisible && progress.alpha == 1f) return
            progress.animate().cancel()
            progress.alpha = 1f
            progress.progress = 5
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
        hideSkeleton()
        loading = false
        swipe.isRefreshing = false
        showProgress(false)
        markContentShown()
    }

    private fun retry() {
        val url = pendingUrl ?: coldStartTarget
            ?: webView.url?.takeUnless { it.isEmpty() || it == "about:blank" }
        if (url == null) {
            errorView.isVisible = false
            return load(HOME_URL)
        }
        // Skeleton first, then reveal it from under the error screen.
        showSkeleton(url, "none") {
            errorView.isVisible = false
            if (coldStartTarget != null || url != webView.url) {
                load(url)
            } else {
                navigationStarted()
                webView.reload()
            }
        }
    }

    /**
     * A real (non-VPN) network with validated internet. An always-on VPN keeps
     * reporting INTERNET, even VALIDATED, after the connection underneath is gone.
     */
    @Suppress("DEPRECATION") // allNetworks: the only way to see the networks under a VPN
    private fun isOnline(): Boolean {
        val cm = getSystemService<ConnectivityManager>() ?: return false
        return cm.allNetworks.any { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@any false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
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
        intent.data?.takeIf(::isOwnUrl)?.let { uri ->
            val url = uri.toString()
            showSkeleton(url, "forward") { load(url) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        if (errorView.isVisible && !loading) retry()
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
