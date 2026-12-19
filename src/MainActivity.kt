package com.rijaalulfajr.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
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
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import org.json.JSONTokener

class MainActivity : Activity() {

    // 0 = auto refresh off. Write 30 for a refresh every 30 seconds.
    private val REFRESH_SECONDS = 0

    // reload the page if the app was away this long (half an hour)
    private val RELOAD_AFTER_MS = 30 * 60 * 1000L

    // splash screen: minimum / maximum time
    private val SPLASH_MIN_MS = 2500L
    private val SPLASH_MAX_MS = 4000L

    private val BG = Color.parseColor("#06150F")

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

    // location dialog, notification ask
    private var locAsked = false
    private var locFlow = false
    private var notifAsked = false
    private var lastLocAsk = 0L
    private var locDialog: AlertDialog? = null

    // first-run setup screen
    private class SRow(
        val st: TextView,
        val btn: Button,
        val ok: () -> Boolean,
        val btnText: () -> String
    )

    private var setupView: View? = null
    private val setupRows = ArrayList<SRow>()
    private var autoDone = false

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

    // splash screen: full picture (res/drawable-nodpi/splash.jpg)
    private fun buildSplash(): View {
        val box = FrameLayout(this)
        box.setBackgroundColor(BG)
        box.isClickable = true
        val img = ImageView(this)
        img.scaleType = ImageView.ScaleType.FIT_CENTER
        img.setImageResource(R.drawable.splash)
        box.addView(
            img,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        return box
    }

    private fun hideSplash() {
        if (splashGone) return
        splashGone = true
        afterSplash()
        val s = splash ?: return
        s.animate().alpha(0f).setDuration(450L).withEndAction {
            try {
                root.removeView(s)
            } catch (e: Exception) {
            }
        }.start()
    }

    // phone location (GPS) is on?
    private fun locationOn(): Boolean {
        return try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (Build.VERSION.SDK_INT >= 28) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (e: Exception) {
            true
        }
    }

    private fun hasLoc(): Boolean {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun notifOk(): Boolean {
        return Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun batteryOk(): Boolean {
        return try {
            (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(packageName)
        } catch (e: Exception) {
            true
        }
    }

    private fun setupDone(): Boolean {
        return getSharedPreferences("rjl", Context.MODE_PRIVATE).getBoolean("setup_done", false)
    }

    // location off: message, else notification permission
    private fun nextStep() {
        if (isFinishing || pendingCallback != null || setupView != null) return
        if (!locAsked && !locationOn()) {
            locAsked = true
            askLocationOn()
        } else {
            askNotif()
        }
    }

    private fun afterSplash() {
        if (!setupDone()) {
            handler.postDelayed({ showSetup() }, 500L)
        } else {
            handler.postDelayed({ nextStep() }, 1500L)
        }
    }

    // show the "turn on location" message (not more than once in 20 seconds)
    private fun askLocationOn() {
        if (isFinishing || setupView != null) return
        val now = System.currentTimeMillis()
        if (now - lastLocAsk < 20000L) return
        lastLocAsk = now
        showLocDialog()
    }

    private fun showLocDialog() {
        try {
            if (locDialog?.isShowing == true) return
            locDialog = AlertDialog.Builder(this)
                .setTitle("لوکیشن بند ہے")
                .setMessage("نماز، سحری اور افطار کے صحیح اوقات کے لیے لوکیشن آن کریں۔")
                .setPositiveButton("آن کریں") { _, _ ->
                    locFlow = true
                    try {
                        startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    } catch (e: Exception) {
                        locFlow = false
                    }
                }
                .setNegativeButton("بعد میں", null)
                .setOnDismissListener {
                    if (!locFlow) askNotif()
                }
                .show()
        } catch (e: Exception) {
            askNotif()
        }
    }

    private fun askNotif() {
        if (setupView != null) return
        if (notifAsked) return
        notifAsked = true
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
            }
        } catch (e: Exception) {
        }
    }

    // ---------- first-run setup screen ----------

    private fun openAppSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        } catch (e: Exception) {
        }
    }

    private fun openNotifSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (e: Exception) {
            openAppSettings()
        }
    }

    private fun askBattery() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                openAppSettings()
            }
        }
    }

    // auto-start pages of different phone makers; the first that opens wins
    private fun openAutoStart() {
        val list = arrayOf(
            "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity"
        )
        for ((p, c) in list) {
            try {
                val i = Intent()
                i.component = ComponentName(p, c)
                startActivity(i)
                return
            } catch (e: Exception) {
            }
        }
        openAppSettings()
    }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        t.gravity = Gravity.START
        return t
    }

    private fun goldBtn(text: String): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 14f
        b.setTextColor(BG)
        val d = GradientDrawable()
        d.setColor(Color.parseColor("#E9C46A"))
        d.cornerRadius = dp(12).toFloat()
        b.background = d
        b.setPadding(dp(14), dp(6), dp(14), dp(6))
        return b
    }

    private fun addRow(
        parent: LinearLayout,
        title: String,
        hint: String,
        ok: () -> Boolean,
        btnText: () -> String,
        action: () -> Unit
    ) {
        val gold = Color.parseColor("#F5D372")
        val cream = Color.parseColor("#E8E2C8")

        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#0E2A20"))
        bg.setStroke(dp(1), Color.parseColor("#8A6D2E"))
        bg.cornerRadius = dp(14).toFloat()
        card.background = bg
        card.setPadding(dp(12), dp(12), dp(12), dp(12))

        val st = tv("○", 24f, Color.parseColor("#9AA39E"), true)
        st.gravity = Gravity.CENTER
        card.addView(st, LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT))

        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.VERTICAL
        mid.setPadding(dp(8), 0, dp(8), 0)
        mid.addView(tv(title, 18f, gold, true))
        mid.addView(tv(hint, 13f, cream, false))
        card.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val btn = goldBtn(btnText())
        btn.setOnClickListener { action() }
        card.addView(
            btn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(12)
        parent.addView(card, lp)
        setupRows.add(SRow(st, btn, ok, btnText))
    }

    private fun refreshSetup() {
        if (setupView == null) return
        for (r in setupRows) {
            val ok = try {
                r.ok()
            } catch (e: Exception) {
                false
            }
            r.st.text = if (ok) "✓" else "○"
            r.st.setTextColor(Color.parseColor(if (ok) "#3EF2C4" else "#9AA39E"))
            r.btn.text = r.btnText()
            r.btn.visibility = if (ok) View.GONE else View.VISIBLE
        }
    }

    private fun showSetup() {
        if (isFinishing || setupView != null) return
        setupRows.clear()

        val sv = ScrollView(this)
        sv.setBackgroundColor(BG)
        sv.isClickable = true
        sv.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(56), dp(20), dp(28))
        sv.addView(col)

        val gold = Color.parseColor("#F5D372")
        val cream = Color.parseColor("#E8E2C8")

        val title = tv("ابتدائی سیٹ اپ", 26f, gold, true)
        title.setPadding(0, 0, 0, dp(6))
        col.addView(title)
        val sub = tv(
            "ایپ کے ٹھیک چلنے کے لیے یہ چار چیزیں آن کر دیں۔ ہر ایک کے آگے بٹن دبائیں۔",
            14f, cream, false
        )
        sub.setPadding(0, 0, 0, dp(18))
        col.addView(sub)

        addRow(
            col, "لوکیشن", "نماز، سحری اور افطار کے صحیح وقت کے لیے",
            { hasLoc() && locationOn() },
            { if (!hasLoc()) "اجازت دیں" else "لوکیشن آن کریں" }
        ) {
            if (!hasLoc()) {
                requestPermissions(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ), 3
                )
            } else {
                locFlow = true
                try {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (e: Exception) {
                    locFlow = false
                }
            }
        }

        addRow(
            col, "نوٹیفکیشن", "ایپ کی اطلاعات ملنے کے لیے",
            { notifOk() },
            { "اجازت دیں" }
        ) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4)
            } else {
                openNotifSettings()
            }
        }

        addRow(
            col, "بیٹری", "گھڑی اور ویجیٹ وقت پر چلنے کے لیے بیٹری کی پابندی ختم کریں",
            { batteryOk() },
            { "اجازت دیں" }
        ) {
            askBattery()
        }

        addRow(
            col, "آٹو اسٹارٹ",
            "کچھ فونز (Infinix، Tecno، Xiaomi وغیرہ) ایپ کو خود بند کر دیتے ہیں۔ کھلنے والے صفحے میں رجال الفجر کو آن کریں",
            { autoDone },
            { "کھولیں" }
        ) {
            autoDone = true
            openAutoStart()
            refreshSetup()
        }

        val done = goldBtn("آگے بڑھیں")
        done.textSize = 18f
        done.setOnClickListener { finishSetup() }
        val dlp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dlp.topMargin = dp(8)
        col.addView(done, dlp)

        setupView = sv
        root.addView(
            sv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        refreshSetup()
    }

    private fun finishSetup() {
        getSharedPreferences("rjl", Context.MODE_PRIVATE).edit()
            .putBoolean("setup_done", true).apply()
        locAsked = true
        notifAsked = true
        val v = setupView ?: return
        setupView = null
        v.animate().alpha(0f).setDuration(300L).withEndAction {
            try {
                root.removeView(v)
            } catch (e: Exception) {
            }
        }.start()
    }

    // ---------- admin data check (also when the app opens) ----------

    private fun syncIfDue() {
        val sp = getSharedPreferences("rjl_ads", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - sp.getLong("checked", 0L) < 15 * 60 * 1000L) return
        val app = applicationContext
        Thread {
            try {
                AdStore.sync(app)
            } catch (e: Exception) {
            }
            ClockWidget.refresh(app)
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

    // admin makruh minutes (ishraq, zawal, ghurub) read from the page for the widget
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
                saveGeo()
                saveMakruh()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap? {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            }

            // the page asks for location (for example when the "maqam" button is tapped)
            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                ) {
                    callback.invoke(origin, true, false)
                    // permission is given but phone location is off: ask to turn it on
                    if (!locationOn()) askLocationOn()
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
            handler.postDelayed({ nextStep() }, 800L)
        } else if (requestCode == 3) {
            if (grantResults.isNotEmpty()) {
                val ok = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
                if (ok) {
                    webView.reload()
                } else if (!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    openAppSettings()
                }
            }
            refreshSetup()
        } else if (requestCode == 4) {
            if (grantResults.isNotEmpty()) {
                val ok = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
                if (!ok && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    openNotifSettings()
                }
            }
            refreshSetup()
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
        } else if (locFlow) {
            // came back after turning location on: reload the page so the place is found
            locFlow = false
            offlineMode = false
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
            webView.reload()
            handler.postDelayed({ askNotif() }, 800L)
        } else if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > RELOAD_AFTER_MS) {
            offlineMode = false
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
            webView.reload()
        }
        if (REFRESH_SECONDS > 0) {
            handler.postDelayed(refresher, REFRESH_SECONDS * 1000L)
        }
        handler.postDelayed(geoSaver, 5000L)
        syncIfDue()
        refreshSetup()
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

// END
