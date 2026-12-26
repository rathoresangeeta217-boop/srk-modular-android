package com.srkmodular.srkwork

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var webView: WebView
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var offlineView: LinearLayout
    private lateinit var retryButton: MaterialButton

    private val scrollStateBridge = ScrollStateBridge()
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageUri: Uri? = null
    private var pendingWebPermission: PermissionRequest? = null

    private var initialPageLoaded = false
    private var lastBackPressMs = 0L

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val request = pendingWebPermission
            pendingWebPermission = null
            if (request != null) {
                if (granted) {
                    request.grant(request.resources)
                } else {
                    request.deny()
                }
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback ?: return@registerForActivityResult
            filePathCallback = null

            if (result.resultCode != RESULT_OK) {
                callback.onReceiveValue(null)
                return@registerForActivityResult
            }

            val data = result.data
            val uris = mutableListOf<Uri>()

            if (data == null || (data.data == null && data.clipData == null)) {
                cameraImageUri?.let { uris.add(it) }
            } else {
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i).uri?.let { uris.add(it) }
                    }
                }
                data.data?.let { uris.add(it) }
            }

            callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashStartTime = System.currentTimeMillis()
        splashScreen.setKeepOnScreenCondition {
            !initialPageLoaded && (System.currentTimeMillis() - splashStartTime) < 1200L
        }

        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        offlineView = findViewById(R.id.offlineView)
        retryButton = findViewById(R.id.retryButton)

        setupInsets()
        setupSwipeRefresh()
        setupWebView()
        setupBackNavigation()

        retryButton.setOnClickListener {
            if (isOnline()) {
                offlineView.visibility = View.GONE
                webView.visibility = View.VISIBLE
                if (webView.url.isNullOrBlank()) {
                    webView.loadUrl(BuildConfig.APP_URL)
                } else {
                    webView.reload()
                }
            } else {
                Toast.makeText(this, R.string.offline_title, Toast.LENGTH_SHORT).show()
            }
        }

        val startUrl = extractLaunchUrl(intent) ?: BuildConfig.APP_URL
        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else if (isOnline()) {
            webView.loadUrl(startUrl)
        } else {
            initialPageLoaded = true
            showOfflineScreen()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val deepLinkUrl = extractLaunchUrl(intent)
        if (!deepLinkUrl.isNullOrBlank()) {
            offlineView.visibility = View.GONE
            webView.visibility = View.VISIBLE
            webView.loadUrl(deepLinkUrl)
        }
    }

    private fun extractLaunchUrl(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return if (data.scheme == "https" && data.host == BuildConfig.ALLOWED_HOST) {
            data.toString()
        } else {
            null
        }
    }

    private fun setupInsets() {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomInset = maxOf(systemBars.bottom, ime.bottom)
            view.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = bottomInset
            )
            insets
        }
    }

    private fun setupSwipeRefresh() {
        swipeRefresh.setColorSchemeResources(R.color.srk_gold, R.color.srk_red)
        swipeRefresh.setProgressBackgroundColorSchemeResource(R.color.srk_navy_surface)
        swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            webView.scrollY > 0 || !scrollStateBridge.canPullToRefresh
        }
        swipeRefresh.setOnRefreshListener {
            if (isOnline()) {
                webView.reload()
            } else {
                swipeRefresh.isRefreshing = false
                showOfflineScreen()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            textZoom = 100
            // Strip "; wv" token so auth/media APIs recognize standard mobile Chromium
            userAgentString = userAgentString.replace("; wv", "")
        }

        webView.addJavascriptInterface(BlobDownloadBridge(this), "AndroidDownloader")
        webView.addJavascriptInterface(scrollStateBridge, "AndroidScroll")

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (offlineView.visibility == View.VISIBLE) {
                    offlineView.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                initialPageLoaded = true
                swipeRefresh.isRefreshing = false
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                injectMobileEnhancements(view)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                return handleUriNavigation(uri)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    initialPageLoaded = true
                    swipeRefresh.isRefreshing = false
                    progressBar.visibility = View.GONE
                    showOfflineScreen()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress >= 100) {
                    progressBar.visibility = View.GONE
                    swipeRefresh.isRefreshing = false
                } else {
                    if (progressBar.visibility != View.VISIBLE && !swipeRefresh.isRefreshing) {
                        progressBar.visibility = View.VISIBLE
                    }
                    progressBar.setProgressCompat(newProgress, true)
                }
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val originHost = request.origin?.host ?: ""
                if (originHost != BuildConfig.ALLOWED_HOST) {
                    request.deny()
                    return
                }

                val needsCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (needsCamera && ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.CAMERA
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    pendingWebPermission = request
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    request.grant(request.resources)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                val acceptTypes = fileChooserParams?.acceptTypes
                    ?.filter { it.isNotBlank() }
                    ?: emptyList()

                val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (acceptTypes.size == 1) acceptTypes.first() else "*/*"
                    if (acceptTypes.size > 1) {
                        putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes.toTypedArray())
                    }
                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }

                val chooserIntent = Intent(Intent.ACTION_CHOOSER).apply {
                    putExtra(Intent.EXTRA_INTENT, contentIntent)
                    putExtra(Intent.EXTRA_TITLE, "Select file")
                }

                // Offer camera capture when images are accepted
                val wantsImage = acceptTypes.isEmpty() || acceptTypes.any {
                    it.contains("image") || it == "*/*"
                }
                if (wantsImage && packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                    createCameraIntent()?.let { camIntent ->
                        chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camIntent))
                    }
                }

                return try {
                    fileChooserLauncher.launch(chooserIntent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val hitResult = view?.hitTestResult
                val extraUrl = hitResult?.extra
                if (!extraUrl.isNullOrBlank()) {
                    val uri = Uri.parse(extraUrl)
                    if (!handleUriNavigation(uri)) {
                        webView.loadUrl(extraUrl)
                    }
                    return false
                }

                // Handle window.open(url) via a temporary WebView to capture target URL
                val tempWebView = WebView(this@MainActivity)
                tempWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        req: WebResourceRequest?
                    ): Boolean {
                        val targetUri = req?.url
                        if (targetUri != null && !handleUriNavigation(targetUri)) {
                            webView.loadUrl(targetUri.toString())
                        }
                        tempWebView.destroy()
                        return true
                    }
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                triggerJsBlobDownload(url, fileName, mimetype ?: "application/octet-stream")
                return@DownloadListener
            }

            try {
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                val request = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimetype)
                    addRequestHeader("User-Agent", userAgent)
                    val cookies = CookieManager.getInstance().getCookie(url)
                    if (!cookies.isNullOrBlank()) {
                        addRequestHeader("Cookie", cookies)
                    }
                    setTitle(fileName)
                    setDescription(getString(R.string.app_name))
                    setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    )
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(
                    this,
                    getString(R.string.downloading_file, fileName),
                    Toast.LENGTH_SHORT
                ).show()
            } catch (_: Exception) {
                openInCustomTab(Uri.parse(url))
            }
        })
    }

    private fun handleUriNavigation(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: ""

        if (scheme == "blob" || scheme == "data") {
            triggerJsBlobDownload(uri.toString(), "srk_export.pdf", "application/pdf")
            return true
        }

        // Keep main app domain and Firebase auth helper hosts inside WebView
        if ((scheme == "https" || scheme == "http") && (
                host == BuildConfig.ALLOWED_HOST ||
                host.endsWith(".firebaseapp.com") ||
                host.endsWith(".web.app")
            )
        ) {
            return false
        }

        // Native app intents: WhatsApp, phone dialer, email, SMS, intent://
        if (scheme in setOf("tel", "mailto", "sms", "whatsapp", "geo") ||
            host == "wa.me" || host == "api.whatsapp.com"
        ) {
            return openExternalIntent(Intent(Intent.ACTION_VIEW, uri))
        }

        if (scheme == "intent") {
            return try {
                val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                if (!openExternalIntent(intent)) {
                    val fallback = intent.getStringExtra("browser_fallback_url")
                    if (!fallback.isNullOrBlank()) {
                        openInCustomTab(Uri.parse(fallback))
                    }
                }
                true
            } catch (_: Exception) {
                true
            }
        }

        // Other external http/https links open smoothly in Chrome Custom Tabs
        if (scheme == "https" || scheme == "http") {
            openInCustomTab(uri)
            return true
        }

        return openExternalIntent(Intent(Intent.ACTION_VIEW, uri))
    }

    private fun openExternalIntent(intent: Intent): Boolean {
        return try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun openInCustomTab(uri: Uri) {
        try {
            val colorParams = CustomTabColorSchemeParams.Builder()
                .setToolbarColor(ContextCompat.getColor(this, R.color.srk_navy))
                .build()
            val customTabsIntent = CustomTabsIntent.Builder()
                .setDefaultColorSchemeParams(colorParams)
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(this, uri)
        } catch (_: Exception) {
            openExternalIntent(Intent(Intent.ACTION_VIEW, uri))
        }
    }

    private fun createCameraIntent(): Intent? {
        return try {
            val cacheDir = File(cacheDir, "camera").apply { mkdirs() }
            val imageFile = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                this,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                imageFile
            )
            cameraImageUri = uri
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun injectMobileEnhancements(view: WebView?) {
        val js = """
            (function() {
              if (window.__srkAndroidEnhanced) return;
              window.__srkAndroidEnhanced = true;

              // 1. Native-feeling touch polish without altering site layout
              var style = document.createElement('style');
              style.textContent = '* { -webkit-tap-highlight-color: transparent !important; } html, body { overscroll-behavior-y: contain; }';
              document.head.appendChild(style);

              // 2. Smart pull-to-refresh guard: disable when inside scrolled containers/modals
              function checkCanRefresh(target) {
                if (window.scrollY > 2) return false;
                var el = target;
                while (el && el !== document.body && el !== document.documentElement) {
                  if (el.scrollTop > 2) return false;
                  var cs = window.getComputedStyle(el);
                  if ((cs.overflowY === 'auto' || cs.overflowY === 'scroll') && el.scrollHeight > el.clientHeight && el.scrollTop > 0) {
                    return false;
                  }
                  el = el.parentElement;
                }
                return true;
              }
              document.addEventListener('touchstart', function(e) {
                try {
                  if (window.AndroidScroll) {
                    window.AndroidScroll.setCanPullToRefresh(checkCanRefresh(e.target));
                  }
                } catch (_) {}
              }, { passive: true });

              // 3. Seamless blob: PDF / Excel / CSV download bridge
              window.__srkDownloadBlob = function(blobUrl, fileName, mimeType) {
                fetch(blobUrl)
                  .then(function(r) { return r.blob(); })
                  .then(function(blob) {
                    var reader = new FileReader();
                    reader.onloadend = function() {
                      if (window.AndroidDownloader) {
                        window.AndroidDownloader.saveBase64File(
                          reader.result || '',
                          fileName || 'srk_export',
                          blob.type || mimeType || 'application/octet-stream'
                        );
                      }
                    };
                    reader.readAsDataURL(blob);
                  })
                  .catch(function() {});
              };

              document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a[href^="blob:"]') : null;
                if (a && a.href) {
                  e.preventDefault();
                  var fname = a.getAttribute('download') || 'srk_export';
                  window.__srkDownloadBlob(a.href, fname, '');
                }
              }, true);

              // Also catch programmatic anchor clicks (used by jsPDF / SheetJS)
              var origClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function() {
                if (this.href && this.href.indexOf('blob:') === 0 && (this.hasAttribute('download') || this.download)) {
                  window.__srkDownloadBlob(this.href, this.download || 'srk_export', '');
                  return;
                }
                return origClick.apply(this, arguments);
              };
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun triggerJsBlobDownload(url: String, fileName: String, mimeType: String) {
        val escapedUrl = url.replace("'", "\\'")
        val escapedName = fileName.replace("'", "\\'")
        val escapedMime = mimeType.replace("'", "\\'")
        webView.evaluateJavascript(
            "if(window.__srkDownloadBlob){window.__srkDownloadBlob('$escapedUrl','$escapedName','$escapedMime');}",
            null
        )
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressMs < 2000L) {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    } else {
                        lastBackPressMs = now
                        Toast.makeText(
                            this@MainActivity,
                            R.string.press_back_again,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        })
    }

    private fun showOfflineScreen() {
        webView.visibility = View.GONE
        offlineView.visibility = View.VISIBLE
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
