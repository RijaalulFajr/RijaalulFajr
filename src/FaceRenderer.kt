package com.rijaalulfajr.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object FaceRenderer {

    private val MONTHS = arrayOf(
        "محرم الحرام", "صفر المظفر", "ربیع الاول", "ربیع الثانی",
        "جمادی الاولیٰ", "جمادی الاخریٰ", "رجب المرجب", "شعبان المعظم",
        "رمضان المبارک", "شوال المکرم", "ذوالقعدہ", "ذوالحجہ"
    )
    private val PRAYERS = arrayOf("فجر", "اشراق", "ظہر", "عصر", "مغرب", "عشاء")
    private const val DIGITS = "۰۱۲۳۴۵۶۷۸۹"

    private fun urNum(n: Int): String {
        val sb = StringBuilder()
        for (ch in n.toString()) sb.append(DIGITS[ch - '0'])
        return sb.toString()
    }

    private fun f12(m: Int): String {
        val mm = ((m % 1440) + 1440) % 1440
        val h = (mm / 60) % 12
        val hh = if (h == 0) 12 else h
        return String.format(Locale.US, "%02d:%02d", hh, mm % 60)
    }

    private fun drawCentered(c: Canvas, text: String, cx: Float, cy: Float, size: Float, color: Int, bold: Boolean) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size
        p.color = color
        p.textAlign = Paint.Align.CENTER
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        p.setShadowLayer(size * 0.18f, 0f, size * 0.06f, Color.argb(235, 0, 0, 0))
        val fm = p.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    fun render(ctx: Context): Bitmap {
        val prefs = ctx.getSharedPreferences("rjl", Context.MODE_PRIVATE)
        val lat = prefs.getString("lat", null)?.toDoubleOrNull() ?: 24.8607
        val lon = prefs.getString("lon", null)?.toDoubleOrNull() ?: 67.0011
        val addr = prefs.getString("addr", null)?.takeIf { it.isNotBlank() }
            ?: "ایپ کھول کر لوکیشن آن کریں"

        val s = 432
        val u = s / 100f
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val now = Calendar.getInstance()
        val calc = PrayerCalc.forDay(lat, lon, now, 20, 10, 15)

        val pri = Color.rgb(255, 246, 209)
        val sec = Color.rgb(245, 211, 114)

        if (calc.valid) {
            val st = calc.status(now)
            val r = 46f * u
            val rect = RectF(50f * u - r, 50f * u - r, 50f * u + r, 50f * u + r)
            val ring = Paint(Paint.ANTI_ALIAS_FLAG)
            ring.style = Paint.Style.STROKE
            ring.strokeWidth = 2.6f * u
            ring.color = Color.argb(60, 255, 255, 255)
            c.drawArc(rect, 0f, 360f, false, ring)
            ring.strokeCap = Paint.Cap.ROUND
            ring.color = if (st.red) Color.rgb(255, 59, 48) else Color.rgb(0, 230, 91)
            val frac = minOf(1.0, maxOf(0.004, st.frac))
            c.drawArc(rect, -90f, (frac * 360.0).toFloat(), false, ring)

            val nextText = PRAYERS[st.nextIndex] + "  " + f12(st.nextMinute)
            drawCentered(c, nextText, 50f * u, 80f * u, 5.2f * u, sec, true)
        }

        val off = if (TimeZone.getDefault().id == "Asia/Karachi") -1L else 0L
        val h = HijrahDate.from(LocalDate.now().plusDays(off))
        val hijri = urNum(h.get(ChronoField.DAY_OF_MONTH)) + " " +
            MONTHS[h.get(ChronoField.MONTH_OF_YEAR) - 1] + " " +
            urNum(h.get(ChronoField.YEAR)) + "ھ"
        drawCentered(c, hijri, 50f * u, 47f * u, 4.6f * u, pri, false)

        val greg = SimpleDateFormat("MMMM d, yyyy", Locale.US).format(now.time)
        drawCentered(c, greg, 50f * u, 54f * u, 4.0f * u, sec, false)

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = 3.9f * u
        tp.color = pri
        tp.setShadowLayer(3.9f * u * 0.18f, 0f, 1f, Color.argb(235, 0, 0, 0))
        val w = (60f * u).toInt()
        val layout = StaticLayout.Builder.obtain(addr, 0, addr.length, tp, w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        c.save()
        c.translate(50f * u - w / 2f, 60.5f * u)
        layout.draw(c)
        c.restore()

        return bmp
    }
}
