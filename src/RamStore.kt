package com.rijaalulfajr.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import org.json.JSONArray
import java.io.File
import java.util.Calendar
import java.util.Locale

object RamStore {

    class State(val type: Char, val atMin: Int, val leftMs: Long, val forced: Boolean)

    private const val P = "rjl_ads"
    private const val HOLD_MS = 15000L
    private const val FORCE_MS = 30000L

    private var nast: Typeface? = null

    private fun sp(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    private fun font(ctx: Context): Typeface {
        nast?.let { return it }
        val t = try {
            ctx.resources.getFont(R.font.nastaleeq)
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
        nast = t
        return t
    }

    private fun f12(m: Int): String {
        val mm = ((m % 1440) + 1440) % 1440
        val h = (mm / 60) % 12
        val hh = if (h == 0) 12 else h
        return String.format(Locale.US, "%02d:%02d", hh, mm % 60)
    }

    // [سحری ختم، افطار] منٹوں میں (ویب سائٹ والا ہی حساب: فجر منفی 10، اور غروب)
    private fun times(ctx: Context, now: Calendar): IntArray? {
        val pr = ctx.getSharedPreferences("rjl", Context.MODE_PRIVATE)
        val lat = pr.getString("lat", null)?.toDoubleOrNull() ?: 24.8607
        val lon = pr.getString("lon", null)?.toDoubleOrNull() ?: 67.0011
        val calc = PrayerCalc.forDay(lat, lon, now, 20, 10, 15)
        if (!calc.valid) return null
        return intArrayOf(calc.fajr - 10, calc.maghrib)
    }

    // آج کی تاریخ ایڈمن کی لگائی تاریخوں میں ہے؟
    private fun inRange(ctx: Context, now: Calendar): Boolean {
        return try {
            val ymd = String.format(
                Locale.US, "%04d-%02d-%02d",
                now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH)
            )
            val arr = JSONArray(sp(ctx).getString("ramDays", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val from = o.optString("from", "")
                var to = o.optString("to", "")
                if (to.isEmpty()) to = from
                if (from.isNotEmpty() && ymd >= from && ymd <= to) return true
            }
            false
        } catch (e: Exception) {
            false
        }
    }

    // اس وقت رمضان والا صفحہ دکھانا ہے؟ نہیں تو null
    fun state(ctx: Context, now: Calendar): State? {
        val t = times(ctx, now) ?: return null
        val a = sp(ctx)
        val nowMs = now.timeInMillis
        if (a.getLong("ram_hold", 0L) > nowMs) return null
        val sec = now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60 + now.get(Calendar.SECOND)
        val ms = now.get(Calendar.MILLISECOND)

        if (a.getLong("ram_force", 0L) > nowMs) {
            val type: Char
            val at: Int
            if (sec < t[0] * 60) {
                type = 's'
                at = t[0]
            } else if (sec < t[1] * 60) {
                type = 'i'
                at = t[1]
            } else {
                type = 's'
                at = t[0]
            }
            var left = (at * 60 - sec).toLong() * 1000L - ms
            if (left < 0) left += 86400000L
            return State(type, at, left, true)
        }

        if (!inRange(ctx, now)) return null
        val ls = a.getInt("ramSeh", 60)
        val li = a.getInt("ramIft", 120)
        if (sec >= t[0] * 60 - ls * 60 && sec < t[0] * 60) {
            return State('s', t[0], (t[0] * 60 - sec).toLong() * 1000L - ms, false)
        }
        if (sec >= t[1] * 60 - li * 60 && sec < t[1] * 60) {
            return State('i', t[1], (t[1] * 60 - sec).toLong() * 1000L - ms, false)
        }
        return null
    }

    // ◐ سے رمضان صفحہ 30 سیکنڈ کے لیے دیکھنا
    fun startForce(ctx: Context) {
        val now = System.currentTimeMillis()
        sp(ctx).edit().putLong("ram_force", now + FORCE_MS).putLong("ram_hold", 0L).apply()
        ClockWidget.scheduleRamAt(ctx, now + FORCE_MS)
    }

    // صفحے پر کلک: نمونہ ہو تو بند، خود کار ہو تو 15 سیکنڈ گھڑی، پھر واپس
    fun dismiss(ctx: Context) {
        val a = sp(ctx)
        val now = System.currentTimeMillis()
        if (a.getLong("ram_force", 0L) > now) {
            a.edit().putLong("ram_force", 0L).apply()
        } else {
            a.edit().putLong("ram_hold", now + HOLD_MS).apply()
            ClockWidget.scheduleRamAt(ctx, now + HOLD_MS)
        }
    }

    // اگلی تبدیلی (شروع، ختم، واپسی) کے وقت الارم
    fun scheduleNext(ctx: Context) {
        try {
            val now = Calendar.getInstance()
            val nowMs = now.timeInMillis
            val a = sp(ctx)
            var best = Long.MAX_VALUE
            fun cand(t: Long) {
                if (t > nowMs + 500L && t < best) best = t
            }
            cand(a.getLong("ram_hold", 0L))
            cand(a.getLong("ram_force", 0L))
            val t = times(ctx, now)
            if (t != null && inRange(ctx, now)) {
                val base = now.clone() as Calendar
                base.set(Calendar.HOUR_OF_DAY, 0)
                base.set(Calendar.MINUTE, 0)
                base.set(Calendar.SECOND, 0)
                base.set(Calendar.MILLISECOND, 0)
                val b = base.timeInMillis
                val ls = a.getInt("ramSeh", 60)
                val li = a.getInt("ramIft", 120)
                cand(b + (t[0] * 60 - ls * 60) * 1000L)
                cand(b + t[0] * 60 * 1000L)
                cand(b + (t[1] * 60 - li * 60) * 1000L)
                cand(b + t[1] * 60 * 1000L)
            }
            if (best != Long.MAX_VALUE) ClockWidget.scheduleRamAt(ctx, best)
        } catch (e: Exception) {
        }
    }

    private fun text(
        c: Canvas, s: String, cx: Float, cy: Float, size: Float,
        color: Int, face: Typeface, thick: Float
    ) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size
        p.color = color
        p.textAlign = Paint.Align.CENTER
        p.typeface = face
        if (thick > 0f) {
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = size * thick
            p.strokeJoin = Paint.Join.ROUND
        }
        p.setShadowLayer(size * 0.18f, 0f, size * 0.06f, Color.argb(235, 0, 0, 0))
        val fm = p.fontMetrics
        c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    // رمضان صفحے کی گول تصویر (گنتی کے ہندسے ویجیٹ خود اوپر لگاتا ہے)
    fun bitmap(ctx: Context, st: State): Bitmap {
        val s = 720
        val sf = s.toFloat()
        val c0 = sf / 2f
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val nf = font(ctx)

        var drawn = false
        val f = File(File(ctx.filesDir, "ram"), if (st.type == 's') "s.jpg" else "i.jpg")
        if (f.isFile) {
            try {
                val src = BitmapFactory.decodeFile(f.path)
                if (src != null) {
                    val crop = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                    val cc = Canvas(crop)
                    val k = maxOf(sf / src.width, sf / src.height)
                    val w = src.width * k
                    val h = src.height * k
                    cc.drawBitmap(src, null, RectF(c0 - w / 2f, c0 - h / 2f, c0 + w / 2f, c0 + h / 2f), null)
                    p.shader = BitmapShader(crop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    cv.drawCircle(c0, c0, 0.99f * c0, p)
                    p.shader = null
                    drawn = true
                }
            } catch (e: Exception) {
            }
        }
        if (!drawn) {
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(
                c0, 0.38f * sf, 0.72f * sf,
                Color.rgb(15, 74, 63), Color.rgb(3, 26, 21), Shader.TileMode.CLAMP
            )
            cv.drawCircle(c0, c0, 0.99f * c0, p)
            p.shader = null
        }

        // لکھائی صاف پڑھنے کے لیے ہلکا اندھیرا
        p.style = Paint.Style.FILL
        p.color = Color.argb(120, 0, 0, 0)
        cv.drawCircle(c0, c0, 0.99f * c0, p)

        // سنگ مرمر جیسی بیرونی پٹی
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.08f * c0
        p.color = Color.rgb(233, 231, 223)
        cv.drawCircle(c0, c0, 0.95f * c0, p)
        p.strokeWidth = 2f
        p.color = Color.argb(70, 0, 0, 0)
        cv.drawCircle(c0, c0, 0.91f * c0, p)

        val gold = Color.rgb(245, 211, 114)
        val cream = Color.rgb(255, 246, 209)
        val title = if (st.type == 's') "انتہائے سحر" else "وقت افطار"
        text(cv, title, c0, 0.21f * sf, 0.085f * sf, gold, nf, 0.03f)
        text(cv, f12(st.atMin), c0, 0.34f * sf, 0.13f * sf, cream, Typeface.DEFAULT_BOLD, 0f)
        text(cv, "باقی وقت", c0, 0.46f * sf, 0.06f * sf, gold, nf, 0.03f)
        return bmp
    }
}
