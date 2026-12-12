package com.rijaalulfajr.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener

class MainActivity : Activity() {

    // 0 = خود بخود ریفریش بند۔ 30 لکھیں تو ہر 30 سیکنڈ بعد ریفریش ہو گا۔
    private val REFRESH_SECONDS = 0

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var pausedAt = 0L
    private var permissionFlow = false
    private var offlineMode = false
    private var pendingOrigin: String? = null
    private var pendingCallback: GeolocationPermissions.Callback? = null
    private var connectivityManager: ConnectivityManager? = null

    private val refresher = object : Runnable {
        override fun run() {
            webView.reload()
            handler.postDelayed(this, REFRESH_SECONDS * 1000L)
        }
    }

    private val geoSaver = object : Runnable {
        override fun run() {
            saveGeo()
            saveMakruh()
            handler.postDelayed(this, 15000L)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                if (offlineMode) {
                    offlineMode = false
                    webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    webView.reload()
                }
            }
        }
    }

    private fun saveGeo() {
        try {
            webView.evaluateJavascript(
                "(function(){try{return localStorage.getItem('rjl_geo')||''}catch(e){return ''}})()"
            ) { raw ->
                try {
                    val v = JSONTokener(raw ?: "").nextValue()
                    if (v is String && v.isNotEmpty()) {
                        val o = JSONObject(v)
                        val lat = o.getDouble("lat").toString()
                        val lon = o.getDouble("lon").toString()
                        val addr = o.optString("a", "")
                        val p = getSharedPreferences("rjl", Context.MODE_PRIVATE)
                        val changed = p.getString("lat", "") != lat ||
                            p.getString("lon", "") != lon ||
                            p.getString("addr", "") != addr
                        if (changed) {
                            p.edit()
                                .putString("lat", lat)
                                .putString("lon", lon)
                                .putString("addr", addr)
                                .apply()
                            ClockWidget.refresh(this@MainActivity)
                        }
                    }
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
        }
    }

    // ایڈمن کے مکروہ منٹ (اشراق، زوال، غروب) صفحے سے پڑھ کر ویجیٹ کے لیے محفوظ کرنا
    private fun saveMakruh() {
        try {
            webView.evaluateJavascript(
                "(function(){try{var P=window.RJLPUB;if(!P||!P.ready)return '';" +
                    "var m=window.RJL.shared().makruh;" +
                    "return JSON.stringify({i:Number(m.ishraqMins),z:Number(m.zawalMins),g:Number(m.ghurubMins)})" +
                    "}catch(e){return ''}})()"
            ) { raw ->
                try {
                    val v = JSONTokener(raw ?: "").nextValue()
                    if (v is String && v.isNotEmpty()) {
                        val o = JSONObject(v)
                        val ish = o.getInt("i")
                        val zaw = o.getInt("z")
                        val ghu = o.getInt("g")
                        if (ish < 0 || zaw < 0 || ghu < 0) return@evaluateJavascript
                        val p = getSharedPreferences("rjl", Context.MODE_PRIVATE)
                        val changed = p.getInt("ish", -1) != ish ||
                            p.getInt("zaw", -1) != zaw ||
                            p.getInt("ghu", -1) != ghu
                        if (changed) {
                            p.edit()
                                .putInt("ish", ish)
                                .putInt("zaw", zaw)
                                .putInt("ghu", ghu)
                                .apply()
                            ClockWidget.refresh(this@MainActivity)
                        }
                    }
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.setGeolocationEnabled(true)
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        s.mediaPlaybackRequiresUserGesture = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.userAgentString = s.userAgentString.replace("; wv", "")

        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame && !offlineMode) {
                    offlineMode = true
                    view.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                    view.loadUrl(request.url.toString())
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                saveGeo()
                saveMakruh()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap? {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                ) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingOrigin = origin
                    pendingCallback = callback
                    permissionFlow = true
                    requestPermissions(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ), 1
                    )
                }
            }
        }

        setContentView(webView)

        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            cm.registerDefaultNetworkCallback(netCallback)
        } catch (e: Exception) {
        }

        webView.loadUrl("https://rijaalulfajr.github.io/Hisnul-almuslim/index-public.html")
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) {
            val ok = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            pendingCallback?.invoke(pendingOrigin, ok, false)
            pendingCallback = null
            pendingOrigin = null
        }
    }

    override fun onPause() {
        super.onPause()
        pausedAt = System.currentTimeMillis()
        handler.removeCallbacks(refresher)
        handler.removeCallbacks(geoSaver)
        saveGeo()
        saveMakruh()
    }

    override fun onResume() {
        super.onResume()
        if (permissionFlow) {
            permissionFlow = false
        } else if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > 10000) {
            offlineMode = false
            webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webView.reload()
        }
        if (REFRESH_SECONDS > 0) {
            handler.postDelayed(refresher, REFRESH_SECONDS * 1000L)
        }
        handler.postDelayed(geoSaver, 5000L)
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            connectivityManager?.unregisterNetworkCallback(netCallback)
        } catch (e: Exception) {
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        super.onBackPressed()
    }
}
