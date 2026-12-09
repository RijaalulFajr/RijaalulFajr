package com.rijaalulfajr.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {

    // 0 = خود بخود ریفریش بند۔ 30 لکھیں تو ہر 30 سیکنڈ بعد ریفریش ہو گا۔
    private val REFRESH_SECONDS = 0

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var pausedAt = 0L
    private var permissionFlow = false
    private var pendingOrigin: String? = null
    private var pendingCallback: GeolocationPermissions.Callback? = null

    private val refresher = object : Runnable {
        override fun run() {
            webView.reload()
            handler.postDelayed(this, REFRESH_SECONDS * 1000L)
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

        webView.webViewClient = WebViewClient()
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
    }

    override fun onResume() {
        super.onResume()
        if (permissionFlow) {
            permissionFlow = false
        } else if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > 10000) {
            webView.reload()
        }
        if (REFRESH_SECONDS > 0) {
            handler.postDelayed(refresher, REFRESH_SECONDS * 1000L)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        super.onBackPressed()
    }
}
