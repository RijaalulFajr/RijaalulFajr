package com.rijaalulfajr.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// islamic month / eid / special day card (same settings as the app)
object CardStore {

    class Card(val key: String, val show: Boolean, val next: Long)

    private const val BASE =
        "https://firestore.googleapis.com/v1/projects/rijaal-ul-fajr/databases/(default)/documents/published/"
    private val MONTHS = arrayOf(
        "محرم الحرام", "صفر المظفر", "ربیع الاول", "ربیع الثانی",
        "جمادی الاولیٰ", "جمادی الاخریٰ", "رجب المرجب", "شعبان المعظم",
        "رمضان المبارک", "شوال المکرم", "ذوالقعدہ", "ذوالحجہ"
    )

    private var cache: JSONObject? = null
    private var cacheTime = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("rjl_card", Context.MODE_PRIVATE)
    private fun file(ctx: Context) = File(ctx.filesDir, "card.json")

    private fun get(u: String): String? {
        return try {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            val s = if (c.responseCode == 200) String(c.inputStream.readBytes()) else null
            c.disconnect()
            s
        } catch (e: Exception) {
            null
        }
    }

    fun syncDue(ctx: Context): Boolean =
        System.currentTimeMillis() - prefs(ctx).getLong("checked", 0L) >= 5 * 60 * 1000L

    fun sync(ctx: Context) {
        val sp = prefs(ctx)
        sp.edit().putLong("checked", System.currentTimeMillis()).apply()
        try {
            val f = JSONObject(get(BASE + "manifest") ?: return).getJSONObject("fields")
            val m = f.getJSONObject("clockic").getJSONObject("mapValue").getJSONObject("fields")
            val v = m.getJSONObject("v").getString("integerValue").toLong()
            val n = m.getJSONObject("n").getString("integerValue").toInt()
            if (v == sp.getLong("v", 0L) && file(ctx).isFile) return
            if (n <= 0 || n > 80) return
            val sb = StringBuilder()
            for (k in 0 until n) {
                val doc = get(BASE + "clockic_" + v + "_" + k) ?: return
                sb.append(
                    JSONObject(doc).getJSONObject("fields").getJSONObject("d").getString("stringValue")
                )
            }
            val text = sb.toString()
            JSONObject(text)
            file(ctx).writeText(text)
            sp.edit().putLong("v", v).apply()
        } catch (e: Exception) {
        }
    }

    private fun data(ctx: Context): JSONObject? {
        return try {
            val f = file(ctx)
            if (!f.isFile) return null
            if (cache == null || f.lastModified() != cacheTime) {
                cache = JSONObject(f.readText())
                cacheTime = f.lastModified()
            }
            cache
        } catch (e: Exception) {
            null
        }
    }

    private fun todayKey(cfg: JSONObject, now: Calendar): String? {
        val off = if (TimeZone.getDefault().id == "Asia/Karachi") -1L else 0L
        val hd = HijrahDate.from(LocalDate.now().plusDays(off))
        val m = hd.get(ChronoField.MONTH_OF_YEAR)
        val d = hd.get(ChronoField.DAY_OF_MONTH)
        val noFast = (m == 10 && d == 1) || (m == 12 && d in 10..13)
        val sd = cfg.optJSONObject("sd")
        if (!noFast && sd != null) {
            val from = sd.optString("from", "")
            val to = sd.optString("to", "").ifEmpty { from }
            val t = String.format(
                Locale.US, "%04d-%02d-%02d",
                now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH)
            )
            if (from.isNotEmpty() && t >= from && t <= to) return "S"
        }
        return when {
            m == 10 && d <= 3 -> "F"
            m == 12 && d in 10..12 -> "A"
            m == 12 && d == 13 -> "13"
            m == 12 && d == 9 -> "H"
            d == 1 -> m.toString()
            else -> null
        }
    }

    // which card is due now, is it on screen, and when does that change
    fun current(ctx: Context, now: Calendar): Card? {
        val cfg = data(ctx)?.optJSONObject("cfg") ?: return null
        if (!cfg.optBoolean("on", true)) return null
        val key = todayKey(cfg, now) ?: return null
        val e = cfg.optJSONObject("each")?.optJSONObject(key)
        val everyMin = if (e != null && e.has("every")) e.optInt("every", 5) else cfg.optInt("every", 5)
        var secs = e?.optInt("secs", 0) ?: 0
        if (secs <= 0) secs = cfg.optInt("secs", 30)
        if (secs <= 0) secs = 30
        val nowMs = now.timeInMillis
        val dayMs = (now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60 +
            now.get(Calendar.SECOND)) * 1000L + now.get(Calendar.MILLISECOND)
        val every = everyMin * 60000L
        val dur = secs * 1000L
        var show = true
        var next = nowMs + 60000L
        if (every > dur) {
            val phase = dayMs % every
            show = phase < dur
            next = nowMs + if (show) dur - phase else every - phase
        }
        if (prefs(ctx).getLong("hold", 0L) > nowMs) show = false
        return Card(key, show, next)
    }

    fun dismiss(ctx: Context) {
        val c = current(ctx, Calendar.getInstance()) ?: return
        prefs(ctx).edit().putLong("hold", c.next).apply()
    }

    private fun arabic(s: String): Boolean = s.count { it.code in 0x064B..0x0652 } >= 4

    private fun font(ctx: Context, id: Int): Typeface {
        return try {
            ctx.resources.getFont(id)
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
    }

    private fun picture(src: String): Bitmap? {
        return try {
            val b = Base64.decode(src.substring(src.indexOf(',') + 1), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(b, 0, b.size)
        } catch (e: Exception) {
            null
        }
    }

    private fun layout(s: String, p: TextPaint, w: Int): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p, w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

    private fun outlined(c: Canvas, l: StaticLayout, y: Float) {
        val p = l.paint
        c.save()
        c.translate((720 - l.width) / 2f, y)
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = p.textSize * 0.2f
        p.color = Color.BLACK
        l.draw(c)
        p.style = Paint.Style.FILL_AND_STROKE
        p.strokeWidth = p.textSize * 0.035f
        p.color = Color.WHITE
        l.draw(c)
        c.restore()
    }

    fun bitmap(ctx: Context, key: String): Bitmap? {
        val d = data(ctx) ?: return null
        val cfg = d.optJSONObject("cfg") ?: return null
        val txt = cfg.optJSONObject("txt")
        var text = if (txt != null && txt.has(key)) txt.optString(key) else when (key) {
            "F", "A" -> "عید مبارک"
            "H" -> "حج مبارک"
            else -> ""
        }
        text = text.trim()
        val pic = picture(d.optJSONObject("img")?.optString(key) ?: "")
        val out = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        cv.save()
        cv.clipPath(Path().apply { addCircle(360f, 360f, 356f, Path.Direction.CW) })
        cv.drawColor(Color.rgb(6, 40, 30))
        if (pic != null) {
            val k = maxOf(720f / pic.width, 720f / pic.height)
            val w = pic.width * k
            val h = pic.height * k
            cv.drawBitmap(pic, null, RectF(360 - w / 2, 360 - h / 2, 360 + w / 2, 360 + h / 2), p)
        }
        cv.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 29f
        p.color = Color.rgb(233, 231, 223)
        cv.drawCircle(360f, 360f, 342f, p)
        // picture without text: show only the picture
        if (pic != null && text.isEmpty()) return out

        val nast = font(ctx, R.font.nastaleeq)
        val sche = font(ctx, R.font.scheherazade)
        val title = when (key) {
            "S" -> cfg.optJSONObject("sd")?.optString("title", "").orEmpty().ifEmpty { "خاص دن" }
            "F" -> "عید الفطر"
            "A" -> "عید الاضحیٰ"
            "13" -> "13 ذوالحجہ"
            "H" -> "یومِ عرفہ"
            else -> "یکم " + MONTHS[((key.toIntOrNull() ?: 1) - 1).coerceIn(0, 11)]
        }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = nast
        tp.textSize = 62f
        val head = layout(title, tp, 460)
        outlined(cv, head, if (text.isEmpty()) 360f - head.height / 2f else 80f)
        if (text.isEmpty()) return out

        var size = if (text.length < 20) 90f else 54f
        var lines: List<StaticLayout>
        while (true) {
            lines = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.map {
                val q = TextPaint(Paint.ANTI_ALIAS_FLAG)
                q.typeface = if (arabic(it)) sche else nast
                q.textSize = size
                layout(it, q, 500)
            }
            if (lines.sumOf { it.height } <= 400 || size <= 16f) break
            size -= 2f
        }
        var y = 220f + maxOf(0, 400 - lines.sumOf { it.height }) / 2f
        for (l in lines) {
            outlined(cv, l, y)
            y += l.height
        }
        return out
    }
}

class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        draw(context, appWidgetManager, appWidgetIds)
        schedule(context)
        trySync(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        draw(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onEnabled(context: Context) {
        schedule(context)
    }

    override fun onDisabled(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(broadcast(context, ACTION_TICK, 7))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TICK -> {
                refresh(context)
                schedule(context)
                trySync(context)
            }
            ACTION_TOGGLE -> {
                val prefs = context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
                if (prefs.getString("mode", "analog") == "digital") {
                    // analog -> digital -> ramadan -> analog
                    prefs.edit().putString("mode", "analog").apply()
                    RamStore.startForce(context)
                } else {
                    prefs.edit().putString("mode", "digital").apply()
                }
                refresh(context)
            }
            ACTION_AD_DISMISS -> {
                AdStore.dismiss(context)
                refresh(context)
            }
            ACTION_RAM_DISMISS -> {
                RamStore.dismiss(context)
                refresh(context)
            }
            ACTION_CARD_DISMISS -> {
                CardStore.dismiss(context)
                refresh(context)
            }
        }
    }

    companion object {
        const val ACTION_TICK = "com.rijaalulfajr.app.WIDGET_TICK"
        const val ACTION_TOGGLE = "com.rijaalulfajr.app.WIDGET_TOGGLE"
        const val ACTION_AD_DISMISS = "com.rijaalulfajr.app.WIDGET_AD_DISMISS"
        const val ACTION_RAM_DISMISS = "com.rijaalulfajr.app.WIDGET_RAM_DISMISS"
        const val ACTION_CARD_DISMISS = "com.rijaalulfajr.app.WIDGET_CARD_DISMISS"

        private const val SYNC_EVERY_MS = 5 * 60 * 1000L

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent {
            val i = Intent(context, ClockWidget::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun schedule(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val next = (System.currentTimeMillis() / 60000L + 1) * 60000L + 500L
            val pi = broadcast(context, ACTION_TICK, 7)
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, next, pi)
            }
        }

        fun scheduleAt(context: Context, at: Long) {
            alarmAt(context, 9, at)
        }

        fun scheduleRamAt(context: Context, at: Long) {
            alarmAt(context, 11, at)
        }

        private fun alarmAt(context: Context, code: Int, at: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = broadcast(context, ACTION_TICK, code)
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at + 300L, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            }
        }

        private fun trySync(context: Context) {
            val sp = context.getSharedPreferences("rjl_ads", Context.MODE_PRIVATE)
            val ads = System.currentTimeMillis() - sp.getLong("checked", 0L) >= SYNC_EVERY_MS
            val card = CardStore.syncDue(context)
            if (!ads && !card) return
            val app = context.applicationContext
            Thread {
                try {
                    if (ads) AdStore.sync(app)
                    if (card) CardStore.sync(app)
                } catch (e: Exception) {
                }
                refresh(app)
            }.start()
        }

        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ClockWidget::class.java))
            if (ids.isNotEmpty()) draw(context, mgr, ids)
        }

        // square area of the widget: [left-right gap, top-bottom gap, side] in pixels
        private fun squareOf(context: Context, mgr: AppWidgetManager, id: Int): IntArray {
            val d = context.resources.displayMetrics.density
            val o = mgr.getAppWidgetOptions(id)
            val port = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            val wDp = if (port) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val hDp = if (port) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            if (wDp <= 0 || hDp <= 0) return intArrayOf(0, 0, (300f * d).toInt())
            val cw = (wDp - 4) * d
            val ch = (hDp - 4) * d
            val side = minOf(cw, ch)
            return intArrayOf(
                ((cw - side) / 2f).toInt(),
                ((ch - side) / 2f).toInt(),
                side.toInt()
            )
        }

        private fun draw(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val prefs = context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
            val digital = prefs.getString("mode", "analog") == "digital"

            val now = Calendar.getInstance()
            val ram = RamStore.state(context, now)
            val cd = RamStore.countdownOn(context)
            val card = CardStore.current(context, now)
            // the last 5 minutes of sehri / iftar are never covered by a card
            val cardBmp = if (card != null && card.show && (ram == null || ram.leftMs > 300000L)) {
                CardStore.bitmap(context, card.key)
            } else null
            val adIdx = if (cardBmp == null && ram == null && !RamStore.inWindow(context, now)) {
                AdStore.tick(context)
            } else -1
            val bmp = if (ram == null) FaceRenderer.render(context) else null
            val adBmp = cardBmp ?: if (adIdx >= 0) AdStore.bitmap(context, adIdx) else null
            val ramBmp = if (ram != null) RamStore.bitmap(context, ram) else null

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_clock)
                val sq = squareOf(context, mgr, id)
                views.setViewPadding(R.id.tap_sq, sq[0], sq[1], sq[0], sq[1])
                views.setViewPadding(R.id.ctl, sq[0], sq[1], sq[0], sq[1])
                views.setViewPadding(R.id.ram_sq, sq[0], sq[1], sq[0], sq[1])

                if (bmp != null) views.setImageViewBitmap(R.id.face, bmp)
                views.setViewVisibility(
                    R.id.analog,
                    if (digital || ram != null) View.GONE else View.VISIBLE
                )

                if (ram != null && ramBmp != null) {
                    views.setImageViewBitmap(R.id.ram_bg, ramBmp)
                    views.setViewVisibility(R.id.ram, View.VISIBLE)
                    views.setViewVisibility(R.id.ram_a, if (cd) View.VISIBLE else View.GONE)
                    views.setViewVisibility(R.id.ram_b, View.GONE)
                    val base = SystemClock.elapsedRealtime() + ram.leftMs
                    for (cid in intArrayOf(R.id.ram_chrono, R.id.ram_chrono_big)) {
                        views.setTextColor(cid, Color.WHITE)
                        views.setChronometerCountDown(cid, true)
                        views.setChronometer(cid, base, null, cd)
                    }
                    views.setTextViewTextSize(
                        R.id.ram_chrono, TypedValue.COMPLEX_UNIT_PX, sq[2] * 0.115f
                    )
                    views.setTextViewTextSize(
                        R.id.ram_chrono_big, TypedValue.COMPLEX_UNIT_PX, sq[2] * 0.16f
                    )
                    views.setOnClickPendingIntent(R.id.ram, broadcast(context, ACTION_RAM_DISMISS, 12))
                } else {
                    views.setViewVisibility(R.id.ram, View.GONE)
                }

                if (adBmp != null) {
                    views.setImageViewBitmap(R.id.ad, adBmp)
                    views.setViewVisibility(R.id.ad, View.VISIBLE)
                    views.setOnClickPendingIntent(
                        R.id.ad,
                        if (cardBmp != null) broadcast(context, ACTION_CARD_DISMISS, 14)
                        else broadcast(context, ACTION_AD_DISMISS, 10)
                    )
                } else {
                    views.setViewVisibility(R.id.ad, View.GONE)
                }

                val open = Intent(context, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                // only the middle of the round clock opens the app
                views.setOnClickPendingIntent(R.id.tap, pi)
                views.setOnClickPendingIntent(R.id.toggle, broadcast(context, ACTION_TOGGLE, 8))
                mgr.updateAppWidget(id, views)
            }
            RamStore.scheduleNext(context)
            if (card != null) alarmAt(context, 13, card.next)
        }
    }
}

// END
