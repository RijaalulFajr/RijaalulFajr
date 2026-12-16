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
    // نیا ڈیٹا (رمضان) لانے کے لیے ورژن؛ بڑھانے سے ایک بار پھر ڈاؤنلوڈ ہوتا ہے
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

    // ایڈمن کا ڈیٹا Firestore سے لانا (بدلا ہو تب ہی)
    fun sync(ctx: Context) {
        val sp = prefs(ctx)
        sp.edit().putLong("checked", System.currentTimeMillis()).apply()
        try {
            val mb = httpGet(BASE + "manifest") ?: return
            val ck = JSONObject(String(mb)).getJSONObject("fields")
                .getJSONObject("clock").getJSONObject("mapValue").getJSONObject("fields")
            val v = ck.getJSONObject("v").getString("integerValue").toLong()
            val n = ck.getJSONObject("n").getString("integerValue").toInt()
            if (v == sp.getLong("v", 0L) && sp.getInt("schema", 0) == SCHEMA) return
            if (n > MAX_CHUNKS) return
            // پہلی بار ڈیٹا آ رہا ہو تو پرانی اطلاع نہیں دکھانی
            val first = sp.getLong("v", 0L) == 0L

            val sb = StringBuilder()
            for (k in 0 until n) {
                val b = httpGet(BASE + "clock_" + v + "_" + k) ?: return
                sb.append(
                    JSONObject(String(b)).getJSONObject("fields")
                        .getJSONObject("d").getString("stringValue")
                )
            }
            val root = JSONObject(sb.toString())
            val pl = root.optJSONArray("playlist") ?: JSONArray()

            val dir = File(ctx.filesDir, "ads")
            dir.mkdirs()
            dir.listFiles()?.forEach { it.delete() }

            val meta = JSONArray()
            for (i in 0 until pl.length()) {
                val item = pl.getJSONObject(i)
                if (item.optString("type") != "image") continue
                val src = item.optString("src")
                val bytes: ByteArray? = when {
                    src.startsWith("data:") ->
                        Base64.decode(src.substring(src.indexOf(',') + 1), Base64.DEFAULT)
                    src.startsWith("http") -> httpGet(src)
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

            // رمضان: سحری اور افطار کی تصویریں
            val rdir = File(ctx.filesDir, "ram")
            rdir.mkdirs()
            rdir.listFiles()?.forEach { it.delete() }
            saveRam(root.optString("ramadanSehri", ""), File(rdir, "s.jpg"))
            saveRam(root.optString("ramadanIftar", ""), File(rdir, "i.jpg"))

            // اطلاع (نوٹیفکیشن): نمبر بدلا ہو تب ہی دکھانی ہے
            val nid = root.optInt("noticeId", 0)
            val ntt = root.optString("noticeTitle", "")
            val ntx = root.optString("noticeText", "")
            var seenNew = sp.getInt("noticeSeen", 0)
            if (nid > 0 && ntx.isNotBlank()) {
                if (!first && nid != seenNew) showNotice(ctx, ntt, ntx)
                seenNew = nid
            }

            val interval = maxOf(10, root.optInt("adIntervalSec", 120))
            sp.edit()
                .putLong("v", v)
                .putInt("schema", SCHEMA)
                .putString("meta", meta.toString())
                .putInt("interval", interval)
                .putLong("until", 0L)
                .putInt("idx", 0)
                .putLong("next", System.currentTimeMillis() + interval * 1000L)
                .putString("ramDays", (root.optJSONArray("ramadanDays") ?: JSONArray()).toString())
                .putInt("ramSeh", root.optInt("ramSeh", 60))
                .putInt("ramIft", root.optInt("ramIft", 120))
                .putInt("ramShow", root.optInt("ramShowSec", 60))
                .putInt("ramGap", root.optInt("ramGapMin", 10))
                .putString("ramMsgs", (root.optJSONArray("ramMsgs") ?: JSONArray()).toString())
                .putInt("noticeSeen", seenNew)
                .apply()
        } catch (e: Exception) {
        }
    }

    // اب کون سا اشتہار دکھانا ہے؟ -1 مطلب گھڑی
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

    // اشتہار پر کلک: اشتہار ہٹ جائے، گھڑی آ جائے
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

    // اشتہار کی گول تصویر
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
