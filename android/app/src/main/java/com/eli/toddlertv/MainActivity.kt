package com.eli.toddlertv

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebMessageCompat
import java.io.IOException
import java.security.cert.Certificate
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val origin = Uri.parse(BuildConfig.REMOTE_ORIGIN)
    private val settings by lazy { getSharedPreferences("remote", Context.MODE_PRIVATE) }
    private lateinit var webView: WebView
    private lateinit var offlineView: View
    private var loadFailed = false
    // The page to open: the remote, or the Parents page with something shared to it.
    private var startUrl = BuildConfig.REMOTE_ORIGIN
    private lateinit var bridge: TvBridge
    private lateinit var homeWifi: HomeWifi
    private val network = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFD9EFFF.toInt())
        }
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(root)

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            root.addView(TextView(this).apply { setText(R.string.webview_update) })
            return
        }

        webView = WebView(this)
        offlineView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(TextView(context).apply {
                setText(R.string.offline)
                setTextColor(0xFF231C2F.toInt())
                gravity = Gravity.CENTER
                textSize = 20f
                setPadding(48, 48, 48, 48)
            })
            addView(Button(context).apply {
                setText(R.string.try_again)
                setOnClickListener { loadRemote() }
            }, LinearLayout.LayoutParams(-2, -2))
        }
        root.addView(offlineView, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Tells the page which app version is installed, so it can offer a newer one.
            userAgentString = "$userAgentString TrokuApp/${BuildConfig.VERSION_CODE}"
        }
        // Needed for the page's confirm dialogs.
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                loadFailed = true
                if (view.settings.cacheMode == WebSettings.LOAD_DEFAULT) {
                    // The page keeps its own offline copy (src/sw.js). This is for a phone that does
                    // not have one yet: the last pages the browser happened to keep.
                    view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                    view.post { startLoad() }
                } else {
                    view.visibility = View.GONE
                    offlineView.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (loadFailed) return
                view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                startUrl = BuildConfig.REMOTE_ORIGIN
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url
                if (isRemoteOrigin(url)) return false
                if (url.scheme == "https" || url.scheme == "http") {
                    try {
                        startActivity(Intent.makeMainSelectorActivity(
                            Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER
                        ).setData(url))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this@MainActivity, R.string.browser_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
                return true
            }
        }
        homeWifi = HomeWifi(applicationContext)
        bridge = TvBridge(settings, ::searchForTvs, ::runOnUiThread, ::scanForTvs, ::askForHelperCode)
        WebViewCompat.addWebMessageListener(webView, "TvBridge", setOf(BuildConfig.REMOTE_ORIGIN)) {
                _, message, sourceOrigin, isMainFrame, reply ->
            if (isMainFrame && isRemoteOrigin(sourceOrigin) &&
                message.type == WebMessageCompat.TYPE_STRING) {
                bridge.receive(message.data, reply)
            }
        }
        val shared = if (savedInstanceState == null) sharedPage(intent) else null
        shared?.let { startUrl = it }
        loadRemote()

        if (savedInstanceState == null && shared == null && !settings.contains(TvBridge.CERTIFICATE_KEY)) scanForTvs()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::bridge.isInitialized) return
        sharedPage(intent)?.let {
            startUrl = it
            loadRemote()
        }
    }

    /**
     * The Parents page with a link shared from another app, such as YouTube, for a new shortcut.
     * It goes after the #, which the browser keeps to itself.
     */
    private fun sharedPage(intent: Intent): String? {
        if (intent.action != Intent.ACTION_SEND || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(2000)?.takeIf { it.isNotBlank() } ?: return null
        val title = (intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE)).orEmpty().take(300)
        return "${BuildConfig.REMOTE_ORIGIN}/admin#share=${Uri.encode(text)}&title=${Uri.encode(title)}"
    }

    // A plain load checks the server for a newer version; loadRemote() starts over after a failure.
    private fun loadRemote() {
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        offlineView.visibility = View.GONE
        webView.visibility = View.VISIBLE
        startLoad()
    }

    private fun startLoad() {
        loadFailed = false
        webView.loadUrl(startUrl)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // Full screen, so little fingers don't find Home and Back. Swiping from an edge shows them briefly.
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }

    @Deprecated("Predictive back is off in the manifest, so this still runs.")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun isRemoteOrigin(uri: Uri): Boolean =
        uri.scheme == "https" && uri.userInfo == null &&
            uri.host.equals(origin.host, ignoreCase = true) &&
            httpsPort(uri) == httpsPort(origin)

    private fun httpsPort(uri: Uri): Int = if (uri.port == -1) 443 else uri.port

    private fun searchForTvs(): List<TvDiscovery.Device> = try {
        TvDiscovery.findDevices(applicationContext)
    } catch (_: InterruptedException) {
        throw IOException("The search was stopped.")
    }

    private fun scanForTvs() {
        val progress = AlertDialog.Builder(this)
            .setMessage(R.string.scanning_tv)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        val scan = network.submit {
            val devices = try {
                TvDiscovery.findDevices(applicationContext)
            } catch (_: InterruptedException) {
                return@submit
            } catch (_: Exception) {
                null
            }
            onUi {
                if (!progress.isShowing) return@onUi
                progress.setOnDismissListener(null)
                progress.dismiss()
                showTvs(devices)
            }
        }
        progress.setOnDismissListener { scan.cancel(true) }
    }

    private fun showTvs(devices: List<TvDiscovery.Device>?) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.select_tv)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.enter_tv_ip) { _, _ -> enterTvIp() }
        if (devices.isNullOrEmpty()) {
            dialog.setMessage(if (devices == null) R.string.tv_scan_failed else R.string.no_tvs_found)
            dialog.setPositiveButton(R.string.scan_tv) { _, _ -> scanForTvs() }
        } else {
            val labels = devices.map { getString(R.string.tv_with_ip, it.name, it.ip) }.toTypedArray()
            dialog.setItems(labels) { _, index -> connect(devices[index]) }
        }
        dialog.show()
    }

    private fun enterTvIp() {
        val input = EditText(this).apply {
            setSingleLine()
            keyListener = DigitsKeyListener.getInstance("0123456789.")
            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
            setHint(R.string.tv_ip_hint)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.tv_ip)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ip = input.text.toString().trim()
                if (!ipv4.matches(ip)) {
                    input.error = getString(R.string.invalid_tv_ip)
                } else {
                    dialog.dismiss()
                    connect(TvDiscovery.Device(ip, ip))
                }
            }
        }
        dialog.show()
    }

    // A TV that already knows this phone lets it straight in; otherwise start pairing.
    private fun connect(device: TvDiscovery.Device) {
        val progress = AlertDialog.Builder(this).setMessage(R.string.connecting_tv).setCancelable(false).show()
        network.execute {
            var pairing: TvPairing? = null
            var known: Certificate? = null
            try {
                known = TvSession(TvIdentity.context, device.ip).use { it.serverCertificate }
            } catch (error: IOException) {
                // The TV does not know this phone. A certificate named like every other phone's
                // would make the TV forget one of them on pairing, so get one of its own first.
                if (error is javax.net.ssl.SSLException && TvIdentity.hasSharedName) TvIdentity.renew()
                try {
                    pairing = TvPairing(TvIdentity.context, device.ip, TvIdentity.certificate)
                } catch (_: IOException) {
                }
            }
            onUi {
                progress.dismiss()
                val certificate = known
                val started = pairing
                when {
                    certificate != null -> save(device, certificate)
                    started != null -> askForCode(device, started)
                    else -> toast(getString(R.string.tv_unreachable))
                }
            }
        }
    }

    private fun askForCode(device: TvDiscovery.Device, pairing: TvPairing) {
        val input = EditText(this).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(6))
        }
        var submitted = false
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.pairing_code)
            .setMessage(R.string.pairing_help)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val code = input.text.toString().trim()
                if (code.length != 6) {
                    input.error = getString(R.string.wrong_code)
                    return@setOnClickListener
                }
                submitted = true
                dialog.dismiss()
                network.execute {
                    var certificate: Certificate? = null
                    var message = R.string.pairing_failed
                    try {
                        certificate = pairing.use { it.finish(code) }
                    } catch (_: WrongCodeException) {
                        message = R.string.wrong_code
                    } catch (_: IOException) {
                    }
                    onUi { certificate?.let { save(device, it) } ?: toast(getString(message)) }
                }
            }
        }
        dialog.setOnDismissListener {
            if (!submitted) network.execute { pairing.close() }
        }
        dialog.show()
    }

    private fun save(device: TvDiscovery.Device, certificate: Certificate) {
        settings.edit()
            .putString(TvBridge.HOST_KEY, device.ip)
            .putString(TvBridge.NAME_KEY, device.name)
            .putString(TvBridge.CERTIFICATE_KEY, TvBridge.fingerprint(certificate))
            .apply()
        toast(getString(R.string.tv_selected, device.name))
    }

    // Toddler TV Helper on the TV shows a code; checking it here proves both sides have the same one.
    private fun askForHelperCode() {
        val host = settings.getString(TvBridge.HOST_KEY, null)
        if (host == null) {
            toast(getString(R.string.helper_needs_tv))
            return
        }
        val input = EditText(this).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(14))
            setHint(R.string.helper_code_hint)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.helper_code)
            .setMessage(R.string.helper_help)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val code = HelperLink.normalize(input.text.toString())
                if (code == null) {
                    input.error = getString(R.string.helper_code_shape)
                    return@setOnClickListener
                }
                dialog.dismiss()
                network.execute {
                    val problem = try {
                        HelperClient.call(host, code, "now")
                        null
                    } catch (error: IOException) {
                        error.message ?: getString(R.string.helper_failed)
                    }
                    onUi {
                        if (problem == null) {
                            settings.edit().putString(TvBridge.HELPER_CODE_KEY, code).apply()
                            toast(getString(R.string.helper_connected))
                        } else toast(problem)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun onUi(action: () -> Unit) = runOnUiThread {
        if (!isFinishing && !isDestroyed) action()
    }

    override fun onDestroy() {
        network.shutdownNow()
        if (::bridge.isInitialized) {
            WebViewCompat.removeWebMessageListener(webView, "TvBridge")
            bridge.close()
            homeWifi.close()
            (webView.parent as? LinearLayout)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private companion object {
        val ipv4 = Regex("""(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)""")
    }
}
