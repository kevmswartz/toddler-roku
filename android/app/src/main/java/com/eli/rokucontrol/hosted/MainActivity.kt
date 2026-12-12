package com.eli.rokucontrol.hosted

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val origin = Uri.parse(BuildConfig.REMOTE_ORIGIN)
    private val settings by lazy { getSharedPreferences("remote", Context.MODE_PRIVATE) }
    private lateinit var webView: WebView
    private lateinit var offlineView: View
    private var loadFailed = false
    private lateinit var bridge: RokuBridge
    private val discoveryExecutor = Executors.newSingleThreadExecutor()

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
        }
        // Needed for the page's confirm dialogs.
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                loadFailed = true
                if (view.settings.cacheMode == WebSettings.LOAD_DEFAULT) {
                    // The Roku still works without internet, so fall back to the last copy.
                    view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                    view.post { startLoad() }
                } else {
                    view.visibility = View.GONE
                    offlineView.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!loadFailed) view.settings.cacheMode = WebSettings.LOAD_DEFAULT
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
        bridge = RokuBridge({ settings.getString(IP_KEY, null) }, ::runOnUiThread, ::editRokuIp)
        WebViewCompat.addWebMessageListener(webView, "RokuBridge", setOf(BuildConfig.REMOTE_ORIGIN)) {
                _, message, sourceOrigin, isMainFrame, reply ->
            if (isMainFrame && isRemoteOrigin(sourceOrigin) &&
                message.type == WebMessageCompat.TYPE_STRING) {
                bridge.receive(message.data, reply)
            }
        }
        loadRemote()

        if (savedInstanceState == null && !settings.contains(IP_KEY)) editRokuIp()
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
        webView.loadUrl(BuildConfig.REMOTE_ORIGIN)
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

    private fun editRokuIp() {
        val input = EditText(this).apply {
            id = View.generateViewId()
            setSingleLine()
            keyListener = DigitsKeyListener.getInstance("0123456789.")
            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
            setHint(R.string.roku_ip_hint)
            setText(settings.getString(IP_KEY, ""))
            setSelection(text.length)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.roku_ip)
            .setMessage(R.string.roku_ip_help)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.scan_roku) { _, _ -> scanForRokus() }
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ip = input.text.toString().trim()
                if (!RokuBridge.isIpv4(ip)) {
                    input.error = getString(R.string.invalid_roku_ip)
                } else {
                    selectRoku(ip, ip)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun scanForRokus() {
        val progress = AlertDialog.Builder(this)
            .setMessage(R.string.scanning_roku)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        val scan = discoveryExecutor.submit {
            val devices = try {
                RokuDiscovery.findDevices()
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: InterruptedException) {
                return@submit
            }
            runOnUiThread {
                if (!progress.isShowing || isFinishing || isDestroyed) return@runOnUiThread
                progress.setOnDismissListener(null)
                progress.dismiss()
                showDiscoveredRokus(devices)
            }
        }
        progress.setOnDismissListener { scan.cancel(true) }
    }

    private fun showDiscoveredRokus(devices: List<RokuDiscovery.Device>?) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.select_roku)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.enter_roku_ip) { _, _ -> editRokuIp() }
        if (devices.isNullOrEmpty()) {
            dialog.setMessage(if (devices == null) R.string.roku_scan_failed else R.string.no_rokus_found)
            dialog.setPositiveButton(R.string.scan_roku) { _, _ -> scanForRokus() }
        } else {
            val labels = devices.map { device ->
                device.name?.let { getString(R.string.roku_device_with_ip, it, device.ip) } ?: device.ip
            }.toTypedArray()
            dialog.setItems(labels) { _, index -> selectRoku(devices[index].ip, labels[index]) }
        }
        dialog.show()
    }

    private fun selectRoku(ip: String, label: String) {
        settings.edit().putString(IP_KEY, ip).apply()
        Toast.makeText(this, getString(R.string.roku_selected, label), Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        discoveryExecutor.shutdownNow()
        if (::bridge.isInitialized) {
            WebViewCompat.removeWebMessageListener(webView, "RokuBridge")
            bridge.close()
            (webView.parent as? LinearLayout)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private companion object {
        const val IP_KEY = "roku_ip"
    }
}
