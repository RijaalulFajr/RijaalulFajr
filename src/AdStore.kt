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
    // نیا ڈیٹا لانے کے لیے ورژن؛ بڑھانے سے ایک بار پھر ڈاؤنلوڈ ہوتا ہے
    private const val SCHEMA = 3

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

    // data URL کی تصویر کو JPEG بنا کر فائل میں رکھنا (رمضان کی تصویریں)
    private fun saveRam(src: String, out: File) {
        try {
            if (!src.startsWith("data:")) return
            val bytes = Base64.decode(src.substring(src.indexOf(',') + 1), Base64.DEFAULT)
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

    // ایڈمن کی اطلاع فون پر نوٹیفکیشن کی شکل میں دکھانا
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

    // manifest سے کسی حصے (clock / clockads / clockcfg) کا [ورژن، ٹکڑے]۔ نہ ہو تو null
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

    // ایک حصہ ٹکڑوں سے جوڑ کر JSON بنانا۔ ناکام ہو تو null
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

    // اشتہاروں کی تصویریں فائلوں میں رکھنا۔ [فہرست، وقفہ سیکنڈ میں] واپس
    private fun buildAds(ctx: Context, src: JSONObject): Pair<JSONArray, Int> {
        val pl = src.optJSONArray("playlist") ?: JSONArray()
        val dir = File(ctx.filesDir, "ads")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }

        val meta = JSONArray()
        for (i in 0 until pl.length()) {
            val item = pl.getJSONObject(i)
            if (item.optString("type") != "image") continue
            val s = item.optString("src")
            val bytes: ByteArray? = when {
                s.startsWith("data:") ->
                    Base64.decode(s.substring(s.indexOf(',') + 1), Base64.DEFAULT)
                s.startsWith("http") -> httpGet(s)
                else -> null
            }
            if (bytes == null) continue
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

    // رمضان کی سیٹنگز اور اطلاع: جو چیز اس حصے میں ہو وہی بدلے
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
        if (o.has("ramOn")) ed.putBoolean("ramOn", o.optBoolean("ramOn", true))

        // اطلاع: نمبر بدلا ہو تب ہی دکھانی ہے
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

    // ایڈمن کا ڈیٹا Firestore سے لانا (بدلا ہو تب ہی): تینوں حصے clock، clockads، clockcfg
    fun sync(ctx: Context) {
        val sp = prefs(ctx)
        sp.edit().putLong("checked", System.currentTimeMillis()).apply()
        try {
            val mb = httpGet(BASE + "manifest") ?: return
            val fields = JSONObject(String(mb)).getJSONObject("fields")
            val c = verOf(fields, "clock") ?: return
            val a = verOf(fields, "clockads")
            val g = verOf(fields, "clockcfg")

            val schemaOk = sp.getInt("schema", 0) == SCHEMA
            val needClock = !schemaOk || c[0] != sp.getLong("v", 0L)
            val needAds = a != null && (!schemaOk || a[0] != sp.getLong("va", 0L))
            val needCfg = g != null && (!schemaOk || g[0] != sp.getLong("vc", 0L))
            if (!needClock && !needAds && !needCfg) return

            // پہلی بار ڈیٹا آ رہا ہو تو پرانی اطلاع نہیں دکھانی
            val first = sp.getLong("v", 0L) == 0L && sp.getLong("vc", 0L) == 0L

            val rootC: JSONObject? =
                if (needClock) (fetchSec
