package com.rijaalulfajr.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object AdStore {

    private const val BASE =
        "https://firestore.googleapis.com/v1/projects/rijaal-ul-fajr/databases/(default)/documents/published/"
    private const val MAX_CHUNKS = 80
    private const val P = "rjl_ads"
    private const val CH = "rjl_notice"
    private const val SCHEMA = 5

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    private fun httpGet(u: String): ByteArray? {
        return try {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (c.responseCode != 200) {
                c.disconnect()
                null
            } else {
                val b = c.inputStream.readBytes()
                c.disconnect()
                b
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseMs(s: String?): Long {
        if (s.isNullOrBlank() || s == "null") return 0L
        s.toLongOrNull()?.let { return it }
        val pats = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd"
        )
        for (p in pats) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                if (p.endsWith("'Z'")) f.timeZone = TimeZone.getTimeZone("UTC")
                return f.parse(s)!!.time
            } catch (e: Exception) {
            }
        }
        return 0L
    }

    private fun metaOf(sp: SharedPreferences): JSONArray {
        return try {
            JSONArray(sp.getString("meta", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
    }

    // picture from data: text or from a web link
    private fun imageBytes(s: String): ByteArray? {
        return try {
            when {
                s.startsWith("data:") ->
                    Base64.decode(s.substring(s.indexOf(',') + 1), Base64.DEFAULT)
                s.startsWith("http") -> httpGet(s)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun saveRam(src: String, out: File) {
        try {
            val bytes = imageBytes(src) ?: return
            var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            val sc = 720f / maxOf(bmp.width, bmp.height)
            if (sc < 1f) {
                bmp = Bitmap.createScaledBitmap(
                    bmp, (bmp.width * sc).toInt(), (bmp.height * sc).toInt(), true
                )
            }
            FileOutputStream(out).use { o -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, o) }
        } catch (e: Exception) {
        }
    }

    private fun showNotice(ctx: Context, title: String, text: String) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CH, "اطلاعات", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val open = Intent(ctx, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                ctx, 21, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(ctx, CH)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(if (title.isBlank()) "رجال الفجر" else title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(5001, n)
        } catch (e: Exception) {
        }
    }

    // manifest entry for a section: [version, chunks] or null
    private fun verOf(fields: JSONObject, name: String): LongArray? {
        return try {
            val m = fields.getJSONObject(name).getJSONObject("mapValue").getJSONObject("fields")
            longArrayOf(
                m.getJSONObject("v").getString("integerValue").toLong(),
                m.getJSONObject("n").getString("integerValue").toLong()
            )
        } catch (e: Exception) {
            null
        }
    }

    // join chunks of one section into a JSON object, null on failure
    private fun fetchSection(name: String, v: Long, n: Int): JSONObject? {
        if (n <= 0 || n > MAX_CHUNKS) return null
        return try {
            val sb = StringBuilder()
            for (k in 0 until n) {
                val b = httpGet(BASE + name + "_" + v + "_" + k) ?: return null
                sb.append(
                    JSONObject(String(b)).getJSONObject("fields")
                        .getJSONObject("d").getString("stringValue")
                )
            }
            JSONObject(sb.toString())
        } catch (e: Exception) {
            null
        }
    }

    // save ad images to files, returns (list, interval seconds)
    private fun buildAds(ctx: Context, src: JSONObject): Pair<JSONArray, Int> {
        // admin "all ads" switch off: empty list
        val pl = if (src.optBoolean("adsOn", true)) {
            src.optJSONArray("playlist") ?: JSONArray()
        } else {
            JSONArray()
        }
        val dir = File(ctx.filesDir, "ads")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }

        val meta = JSONArray()
        for (i in 0 until pl.length()) {
            val item = pl.getJSONObject(i)
            if (item.optString("type") != "image") continue
            val bytes = imageBytes(item.optString("src")) ?: continue
            var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val sc = 720f / maxOf(bmp.width, bmp.height)
            if (sc < 1f) {
                bmp = Bitmap.createScaledBitmap(
                    bmp, (bmp.width * sc).toInt(), (bmp.height * sc).toInt(), true
                )
            }
            val f = File(dir, "ad_$i.png")
            FileOutputStream(f).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            meta.put(
                JSONObject()
                    .put("f", f.name)
                    .put("d", maxOf(1, item.optInt("duration", 10)))
                    .put("s", parseMs(item.opt("startDate")?.toString()))
                    .put("e", parseMs(item.opt("endDate")?.toString()))
            )
        }
        return Pair(meta, maxOf(10, src.optInt("adIntervalSec", 120)))
    }

    // ramadan settings and notice: only keys present are changed
    private fun applyCfg(
        ctx: Context, ed: SharedPreferences.Editor, o: JSONObject,
        sp: SharedPreferences, first: Boolean
    ) {
        if (o.has("ramadanDays")) {
            ed.putString("ramDays", (o.optJSONArray("ramadanDays") ?: JSONArray()).toString())
        }
        if (o.has("ramSeh")) ed.putInt("ramSeh", o.optInt("ramSeh", 60))
        if (o.has("ramIft")) ed.putInt("ramIft", o.optInt("ramIft", 120))
        if (o.has("ramShowSec")) ed.putInt("ramShow", o.optInt("ramShowSec", 60))
        if (o.has("ramGapMin")) ed.putInt("ramGap", o.optInt("ramGapMin", 10))
        if (o.has("ramMsgs")) {
            ed.putString("ramMsgs", (o.optJSONArray("ramMsgs") ?: JSONArray()).toString())
        }
        // main ramadan switch AND the card switch of this widget ("all")
        if (o.has("ramOn") || o.has("ws") || o.has("widgetSehri")) {
            val ws = o.optJSONObject("ws")
            val card = if (ws != null && ws.has("all")) {
                ws.optBoolean("all", true)
            } else {
                o.optBoolean("widgetSehri", true)
            }
            ed.putBoolean("ramOn", o.optBoolean("ramOn", true) && card)
        }
        // countdown on/off and daily switch
        if (o.has("ramCd")) ed.putBoolean("ramCd", o.optBoolean("ramCd", true))
        if (o.has("ramDaily")) ed.putBoolean("ramDaily", o.optBoolean("ramDaily", false))

        if (o.has("noticeId")) {
            val nid = o.optInt("noticeId", 0)
            val ntt = o.optString("noticeTitle", "")
            val ntx = o.optString("noticeText", "")
            if (nid > 0 && ntx.isNotBlank()) {
                if (!first && nid != sp.getInt("noticeSeen", 0)) showNotice(ctx, ntt, ntx)
                ed.putInt("noticeSeen", nid)
            }
        }
    }

    // fetch admin data: clock + clockads + clockcfg + clockram (same as website)
    fun sync(ctx: Context) {
        val sp = prefs(ctx)
        sp.edit().putLong("checked", System.currentTimeMillis()).apply()
        try {
            val mb = httpGet(BASE + "manifest") ?: return
            val fields = JSONObject(String(mb)).getJSONObject("fields")
            val c = verOf(fields, "clock") ?: return
            val a = verOf(fields, "clockads")
            val g = verOf(fields, "clockcfg")
            val r = verOf(fields, "clockram")

            val schemaOk = sp.getInt("schema", 0) == SCHEMA
            val needClock = !schemaOk || c[0] != sp.getLong("v", 0L)
            val needAds = a != null && (!schemaOk || a[0] != sp.getLong("va", 0L))
            val needCfg = g != null && (!schemaOk || g[0] != sp.getLong("vc", 0L))
            val needRam = r != null && (!schemaOk || r[0] != sp.getLong("vr", 0L))
            if (!needClock && !needAds && !needCfg && !needRam) return

            val first = sp.getLong("v", 0L) == 0L && sp.getLong("vc", 0L) == 0L

            val rootC: JSONObject? =
                if (needClock) (fetchSection("clock", c[0], c[1].toInt()) ?: return) else null
            val rootA: JSONObject? =
                if (needAds && a != null) (fetchSection("clockads", a[0], a[1].toInt()) ?: return) else null
            val rootG: JSONObject? =
                if (needCfg && g != null) (fetchSection("clockcfg", g[0], g[1].toInt()) ?: return) else null
            val rootR: JSONObject? =
                if (needRam && r != null) (fetchSection("clockram", r[0], r[1].toInt()) ?: return) else null

            val adSrc: JSONObject? = if (a != null) rootA else rootC
            val built = if (adSrc != null) buildAds(ctx, adSrc) else null

            // sehri / iftar pictures are published separately ("clockram")
            val imgSrc: JSONObject? = if (r != null) rootR else rootC
            if (imgSrc != null) {
                val rdir = File(ctx.filesDir, "ram")
                rdir.mkdirs()
                rdir.listFiles()?.forEach { it.delete() }
                saveRam(imgSrc.optString("ramadanSehri", ""), File(rdir, "s.jpg"))
                saveRam(imgSrc.optString("ramadanIftar", ""), File(rdir, "i.jpg"))
            }

            val ed = sp.edit()
            ed.putInt("schema", SCHEMA)
            if (rootC != null) ed.putLong("v", c[0])
            if (rootA != null && a != null) ed.putLong("va", a[0])
            if (rootG != null && g != null) ed.putLong("vc", g[0])
            if (rootR != null && r != null) ed.putLong("vr", r[0])

            if (built != null) {
                ed.putString("meta", built.first.toString())
                    .putInt("interval", built.second)
                    .putLong("until", 0L)
                    .putInt("idx", 0)
                    .putLong("next", System.currentTimeMillis() + built.second * 1000L)
            }

            val cfgSrc: JSONObject? = if (g != null) rootG else rootC
            if (cfgSrc != null) applyCfg(ctx, ed, cfgSrc, sp, first)
            ed.apply()
        } catch (e: Exception) {
        }
    }

    fun tick(ctx: Context): Int {
        val sp = prefs(ctx)
        val meta = metaOf(sp)
        val n = meta.length()
        if (n == 0) return -1
        val now = System.currentTimeMillis()
        val until = sp.getLong("until", 0L)
        val interval = sp.getInt("interval", 120) * 1000L
        if (until > now) return sp.getInt("cur", 0)
        if (until != 0L) {
            sp.edit()
                .putLong("until", 0L)
                .putLong("next", now + interval)
                .putInt("idx", (sp.getInt("cur", 0) + 1) % n)
                .apply()
        }
        if (now < sp.getLong("next", 0L)) return -1
        val start = sp.getInt("idx", 0)
        for (o in 0 until n) {
            val i = (start + o) % n
            val m = meta.getJSONObject(i)
            val s = m.optLong("s", 0L)
            val e = m.optLong("e", 0L)
            if ((s == 0L || now >= s) && (e == 0L || now <= e)) {
                val endAt = now + m.optInt("d", 10) * 1000L
                sp.edit().putLong("until", endAt).putInt("cur", i).apply()
                ClockWidget.scheduleAt(ctx, endAt)
                return i
            }
        }
        return -1
    }

    fun dismiss(ctx: Context) {
        val sp = prefs(ctx)
        val n = metaOf(sp).length()
        if (n == 0) return
        val now = System.currentTimeMillis()
        sp.edit()
            .putLong("until", 0L)
            .putLong("next", now + sp.getInt("interval", 120) * 1000L)
            .putInt("idx", (sp.getInt("cur", 0) + 1) % n)
            .apply()
    }

    fun bitmap(ctx: Context, i: Int): Bitmap? {
        return try {
            val m = metaOf(prefs(ctx)).getJSONObject(i)
            val f = File(File(ctx.filesDir, "ads"), m.getString("f"))
            val src = BitmapFactory.decodeFile(f.path) ?: return null
            val s = 720
            val c0 = s / 2f
            val crop = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val cc = Canvas(crop)
            val k = maxOf(s.toFloat() / src.width, s.toFloat() / src.height)
            val w = src.width * k
            val h = src.height * k
            cc.drawBitmap(src, null, RectF(c0 - w / 2f, c0 - h / 2f, c0 + w / 2f, c0 + h / 2f), null)

            val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = BitmapShader(crop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cv.drawCircle(c0, c0, 0.99f * c0, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = 0.08f * c0
            p.color = Color.rgb(233, 231, 223)
            cv.drawCircle(c0, c0, 0.95f * c0, p)
            out
        } catch (e: Exception) {
            null
        }
    }
}

// END
