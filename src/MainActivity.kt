package com.rijaalulfajr.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import org.json.JSONTokener

class MainActivity : Activity() {

    // 0 = خود بخود ریفریش بند۔ 30 لکھیں تو ہر 30 سیکنڈ بعد ریفریش ہو گا۔
    private val REFRESH_SECONDS = 0

    // ایپ باہر رہنے کے بعد اتنی دیر گزرے تو صفحہ دوبارہ لوڈ ہو (آدھا گھنٹہ)
    private val RELOAD_AFTER_MS = 30 * 60 * 1000L

    // ---------- تعارفی صفحہ (یہاں لکھائی بدلیں) ----------
    private val SPLASH_TITLE = "رجال الفجر"
    private val SPLASH_LINES = arrayOf(
        "یہاں اپنے ادارے کے بارے میں پہلی بات لکھیں",
        "یہاں دوسری بات لکھیں"
    )
    private val SPLASH_FOOTER = "جملہ حقوق محفوظ ہیں © رجال الفجر"
    private val SPLASH_MIN_MS = 2500L
    private val SPLASH_MAX_MS = 7000L
    // -------------------------------------------------------

    private val BG = Color.parseColor("#06150F")
    private val GOLD = Color.parseColor("#F5D372")
    private val CREAM = Color.parseColor("#FFF6D1")

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private var splash: View? = null
    private var splashGone = false
    private var pageLoaded = false
    private var splashStart = 0L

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

    private val splashCheck = object : Runnable {
        override fun run() {
            if (splashGone) return
            val el = System.currentTimeMillis() - splashStart
            if (el >= SPLASH_MAX_MS) {
                hideSplash()
                return
            }
            if (pageLoaded && el >= SPLASH_MIN_MS) {
                try {
                    webView.evaluateJavascript(
                        "(function(){try{return (window.RJLPUB&&window.RJLPUB.ready)?'1':'0'}catch(e){return '0'}})()"
                    ) { r ->
                        if (r != null && r.contains("1")) hideSplash()
                    }
                } catch (e: Exception) {
                }
            }
            handler.postDelayed(this, 250L)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                if (offlineMode) {
                    offlineMode = false
                    webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
                    webView.reload()
                }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun nastFont(): Typeface {
        return try {
            resources.getFont(R.font.nastaleeq)
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
    }

    private fun tv(text: String, sp: Float, color: Int, face: Typeface): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        t.typeface = face
        t.gravity = Gravity.CENTER
        t.setLineSpacing(0f, 1.3f)
        return t
    }

    private fun buildSplash(): View {
        val face = nastFont()
        val box = FrameLayout(this)
        box.setBackgroundColor(BG)
        box.isClickable = true

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setPadding(dp(32), dp(32), dp(32), dp(32))

        val logo = ImageView(this)
        logo.setImageResource(R.mipmap.ic_launcher)
        col.addView(logo, LinearLayout.LayoutParams(dp(130), dp(130)))

        val title = tv(SPLASH_TITLE, 36f, GOLD, face)
        val tlp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        tlp.topMargin = dp(18)
        col.addView(title, tlp)

        val line = View(this)
        line.setBackgroundColor(GOLD)
        val llp = LinearLayout.LayoutParams(dp(90), dp(2))
        llp.topMargin = dp(14)
        llp.bottomMargin = dp(14)
        col.addView(line, llp)

        for (s in SPLASH_LINES) {
            val t = tv(s, 20f, CREAM, face)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(8)
            col.addView(t, lp)
        }

        box.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val footer = tv(SPLASH_FOOTER, 14f, GOLD, face)
        val flp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        flp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        flp.bottomMargin = dp(28)
        box.addView(footer, flp)

        return box
    }

    private fun hideSplash() {
        if (splashGone) return
        splashGone = true
        val s = splash ?: return
        s.animate().alpha(0f).setDuration(450L).withEndAction {
            try {
                root.removeView(s)
            } catch (e: Exception) {
            }
        }.start()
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

    // صفحہ اسکرین سے چوڑا ہو تو دائیں بائیں ہلنا بند
    private fun lockHorizontal() {
        try {
            webView.evaluateJavascript(
                "(function(){try{var d=document.documentElement,b=document.body;" +
                    "d.style.overflowX='hidden';b.style.overflowX='hidden';" +
                    "d.style.maxWidth='100%';d.style.overscrollBehavior='none';" +
                    "b.style.overscrollBehavior='none'}catch(e){}})()",
                null
            )
        } catch (e: Exception) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawable(ColorDrawable(BG))
        try {
            window.statusBarColor = BG
            window.navigationBarColor = BG
            var flags = window.decorView.systemUiVisibility
            flags = flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            flags = flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            window.decorView.systemUiVisibility = flags
        } catch (e: Exception) {
        }

        webView = WebView(this)
        webView.setBackgroundColor(BG)
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.isHorizontalScrollBarEnabled = false
        webView.setOnScrollChangeListener { v, scrollX, scrollY, _, _ ->
            if (scrollX != 0) v.scrollTo(0, scrollY)
        }

        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.setGeolocationEnabled(true)
        s.cacheMode = WebSettings.LOAD_DEFAULT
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
                pageLoaded = true
                lockHorizontal()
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

        root = FrameLayout(this)
        root.setBackgroundColor(BG)
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val sp = buildSplash()
        splash = sp
        root.addView(
            sp,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            cm.registerDefaultNetworkCallback(netCallback)
        } catch (e: Exception) {
        }

        splashStart = System.currentTimeMillis()
        webView.loadUrl("https://rijaalulfajr.github.io/Hisnul-almuslim/index-public.html")
        handler.postDelayed(splashCheck, 250L)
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
        } else if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > RELOAD_AFTER_MS) {
            offlineMode = false
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
            webView.reload()
        }
        if (REFRESH_SECONDS > 0) {
            handler.postDelayed(refresher, REFRESH_SECONDS * 1000L)
        }
        handler.postDelayed(geoSaver, 5000L)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(splashCheck)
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
