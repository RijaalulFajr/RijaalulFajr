package com.rijaalulfajr.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.sin

object FaceRenderer {

    private val MONTHS = arrayOf(
        "محرم الحرام", "صفر المظفر", "ربیع الاول", "ربیع الثانی",
        "جمادی الاولیٰ", "جمادی الاخریٰ", "رجب المرجب", "شعبان المعظم",
        "رمضان المبارک", "شوال المکرم", "ذوالقعدہ", "ذوالحجہ"
    )
    private val GREG_MONTHS = arrayOf(
        "جنوری", "فروری", "مارچ", "اپریل", "مئی", "جون",
        "جولائی", "اگست", "ستمبر", "اکتوبر", "نومبر", "دسمبر"
    )
    private val DAYS = arrayOf(
        "اتوار", "پیر", "منگل", "بدھ", "جمعرات", "جمعہ", "ہفتہ"
    )
    // آخری لفظ "طلوع آفتاب" ہے (خاص کوڈ میں لکھا ہے تاکہ گڑبڑ نہ ہو)
    private val PRAYERS = arrayOf(
        "فجر", "اشراق", "ظہر", "عصر", "مغرب", "عشاء",
        "\u0637\u0644\u0648\u0639 \u0622\u0641\u062a\u0627\u0628"
    )
    private const val DIGITS = "۰۱۲۳۴۵۶۷۸۹"

    private var nast: Typeface? = null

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

    private fun fitSize(text: String, face: Typeface, maxW: Float, start: Float, min: Float): Float {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = face
        var s = start
        tp.textSize = s
        while (s > min && tp.measureText(text) > maxW) {
            s -= 1f
            tp.textSize = s
        }
        return s
    }

    // پتہ چھوٹا کر کے حروف بڑے رکھنا: پاکستان، پھر سندھ، پھر ڈویژن ہٹتے ہیں
    private fun pickAddress(addr: String, face: Typeface, maxW: Float, start: Float, good: Float): Pair<String, Float> {
        val parts = addr.split("،").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        fun join() = parts.joinToString("، ")
        fun drop(key: String) {
            val it = parts.iterator()
            while (it.hasNext()) {
                if (it.next().contains(key) && parts.size > 1) it.remove()
            }
        }
        drop("پاکستان")
        var text = join()
        var size = fitSize(text, face, maxW, start, start * 0.4f)
        if (size < good) {
            drop("سندھ")
            text = join()
            size = fitSize(text, face, maxW, start, start * 0.4f)
        }
        if (size < good) {
            drop("ڈویژن")
            text = join()
            size = fitSize(text, face, maxW, start, start * 0.4f)
        }
        return Pair(text, size)
    }

    // thick: لکھائی کے گرد باریک کنارہ لگا کر موٹا کرتا ہے
    private fun drawCentered(
        c: Canvas, text: String, cx: Float, cy: Float, size: Float,
        color: Int, bold: Boolean, face: Typeface? = null, thick: Float = 0f
    ) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size
        p.color = color
        p.textAlign = Paint.Align.CENTER
        p.typeface = face ?: (if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
        if (thick > 0f) {
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = size * thick
            p.strokeJoin = Paint.Join.ROUND
        }
        p.setShadowLayer(size * 0.18f, 0f, size * 0.06f, Color.argb(235, 0, 0, 0))
        val fm = p.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    private fun mkPaint(size: Float, color: Int, face: Typeface, thick: Float): TextPaint {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = size
        p.color = color
        p.textAlign = Paint.Align.LEFT
        p.typeface = face
        if (thick > 0f) {
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = size * thick
            p.strokeJoin = Paint.Join.ROUND
        }
        p.setShadowLayer(size * 0.18f, 0f, size * 0.06f, Color.argb(235, 0, 0, 0))
        return p
    }

    // ہجری تاریخ: ہندسے نستعلیق میں، مہینہ اور ھ پہلے والے فونٹ میں، پورا بیچ میں
    private fun drawHijri(
        c: Canvas, day: String, month: String, year: String,
        cx: Float, cy: Float, size: Float, color: Int, nf: Typeface
    ) {
        val pm = mkPaint(size, color, Typeface.DEFAULT, 0.03f)
        val pn = mkPaint(size * 1.15f, color, nf, 0.03f)
        val suffix = "ھ"
        val wSuf = pm.measureText(suffix)
        val wYear = pn.measureText(year)
        val wMonth = pm.measureText(month)
        val wDay = pn.measureText(day)
        val gap = size * 0.35f
        val total = wSuf + wYear + gap + wMonth + gap + wDay
        var x = cx - total / 2f
        val fm = pm.fontMetrics
        val base = cy - (fm.ascent + fm.descent) / 2f
        c.drawText(suffix, x, base, pm); x += wSuf
        c.drawText(year, x, base, pn); x += wYear + gap
        c.drawText(month, x, base, pm); x += wMonth + gap
        c.drawText(day, x, base, pn)
    }

    fun render(ctx: Context): Bitmap {
        val prefs = ctx.getSharedPreferences("rjl", Context.MODE_PRIVATE)
        val lat = prefs.getString("lat", null)?.toDoubleOrNull() ?: 24.8607
        val lon = prefs.getString("lon", null)?.toDoubleOrNull() ?: 67.0011
        val addr = prefs.getString("addr", null)?.takeIf { it.isNotBlank() }
            ?: "ایپ کھول کر لوکیشن آن کریں"
        val digital = prefs.getString("mode", "analog") == "digital"
        // ایڈمن کے مکروہ منٹ (ایپ سے آتے ہیں، ایپ نہ کھلی ہو تو ڈیفالٹ 20، 10، 15)
        val ish = prefs.getInt("ish", 20)
        val zaw = prefs.getInt("zaw", 10)
        val ghu = prefs.getInt("ghu", 15)
        val nf = font(ctx)

        val s = 720
        val sf = s.toFloat()
        val c0 = sf / 2f
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)

        val now = Calendar.getInstance()
        val calc = PrayerCalc.forDay(lat, lon, now, ish, zaw, ghu)

        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // پس منظر (نیم شفاف، شیشے جیسا)
        p.style = Paint.Style.FILL
        if (digital) {
            p.shader = RadialGradient(
                c0, 0.38f * sf, 0.72f * sf,
                Color.argb(165, 24, 52, 120), Color.argb(165, 4, 10, 34), Shader.TileMode.CLAMP
            )
        } else {
            p.shader = RadialGradient(
                c0, 0.38f * sf, 0.72f * sf,
                Color.argb(165, 15, 74, 63), Color.argb(165, 3, 26, 21), Shader.TileMode.CLAMP
            )
        }
        cv.drawCircle(c0, c0, 0.99f * c0, p)
        p.shader = null

        // سنگ مرمر جیسی بیرونی پٹی
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.08f * c0
        p.color = Color.rgb(233, 231, 223)
        cv.drawCircle(c0, c0, 0.95f * c0, p)
        p.strokeWidth = 2f
        p.color = Color.argb(70, 0, 0, 0)
        cv.drawCircle(c0, c0, 0.91f * c0, p)

        // ہرا / لال دائرہ
        if (calc.valid) {
            val st = calc.status(now)
            val rArc = 0.951f * c0
            val lw = 0.014f * sf
            p.style = Paint.Style.STROKE
            p.strokeWidth = lw
            p.color = Color.argb(35, 0, 0, 0)
            cv.drawCircle(c0, c0, rArc, p)
            val col = if (st.red) Color.rgb(214, 48, 40) else Color.rgb(22, 163, 74)
            p.color = col
            p.strokeCap = Paint.Cap.ROUND
            p.setShadowLayer(lw * 0.6f, 0f, 0f, col)
            val rect = RectF(c0 - rArc, c0 - rArc, c0 + rArc, c0 + rArc)
            val frac = minOf(1.0, maxOf(0.004, st.frac))
            cv.drawArc(rect, -90f, (frac * 360.0).toFloat(), false, p)
            p.clearShadowLayer()
            p.strokeCap = Paint.Cap.BUTT
        }

        val ri = 0.9144f * c0

        if (!digital) {
            // منٹ کے نشان
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f
            p.color = Color.argb(95, 245, 211, 114)
            for (i in 0 until 60) {
                if (i % 5 == 0) continue
                val a = i * Math.PI / 30.0 - Math.PI / 2.0
                val x1 = c0 + (cos(a) * ri).toFloat()
                val y1 = c0 + (sin(a) * ri).toFloat()
                val x2 = c0 + (cos(a) * (ri - 0.012f * sf)).toFloat()
                val y2 = c0 + (sin(a) * (ri - 0.012f * sf)).toFloat()
                cv.drawLine(x1, y1, x2, y2, p)
            }

            // 1 سے 12 کے ہندسے
            val dp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            dp.textSize = 0.058f * sf
            dp.typeface = Typeface.DEFAULT_BOLD
            dp.textAlign = Paint.Align.CENTER
            dp.color = Color.rgb(255, 232, 150)
            dp.setShadowLayer(dp.textSize * 0.12f, 0f, 0f, Color.BLACK)
            val fm = dp.fontMetrics
            val rd = ri - 0.048f * sf
            for (h in 1..12) {
                val a = h * Math.PI / 6.0 - Math.PI / 2.0
                val x = c0 + (cos(a) * rd).toFloat()
                val y = c0 + (sin(a) * rd).toFloat() - (fm.ascent + fm.descent) / 2f
                cv.drawText(h.toString(), x, y, dp)
            }
        }

        val pri = Color.rgb(255, 246, 209)
        val sec = Color.rgb(245, 211, 114)

        // بدلنے کا نشان (◐) نماز کے وقت کے نیچے بیچ میں
        val ic = 0.835f * sf
        val ir = 0.026f * sf
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f
        p.color = Color.argb(200, 245, 211, 114)
        cv.drawCircle(c0, ic, ir, p)
        p.style = Paint.Style.FILL
        cv.drawArc(RectF(c0 - ir, ic - ir, c0 + ir, ic + ir), -90f, 180f, true, p)

        // دن کا نام (بڑا اور موٹا)
        val dayY = if (digital) 0.16f else 0.215f
        val dayName = DAYS[now.get(Calendar.DAY_OF_WEEK) - 1]
        drawCentered(cv, dayName, c0, dayY * sf, 0.063f * sf, sec, false, nf, 0.03f)

        // ہجری تاریخ
        val off = if (TimeZone.getDefault().id == "Asia/Karachi") -1L else 0L
        val hd = HijrahDate.from(LocalDate.now().plusDays(off))
        val hijriY = if (digital) 0.232f else 0.292f
        drawHijri(
            cv,
            urNum(hd.get(ChronoField.DAY_OF_MONTH)),
            MONTHS[hd.get(ChronoField.MONTH_OF_YEAR) - 1],
            urNum(hd.get(ChronoField.YEAR)),
            c0, hijriY * sf, 0.05f * sf, pri, nf
        )

        // انگریزی تاریخ: ہندسے انگلش، مہینہ اردو نستعلیق
        val gregY = if (digital) 0.312f else 0.375f
        val greg = now.get(Calendar.DAY_OF_MONTH).toString() + " " +
            GREG_MONTHS[now.get(Calendar.MONTH)] + " " +
            now.get(Calendar.YEAR).toString()
        drawCentered(cv, greg, c0, gregY * sf, 0.06f * sf, sec, false, nf, 0.03f)

        // ڈیجیٹل وقت
        if (digital) {
            val mins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            drawCentered(cv, f12(mins), c0, 0.47f * sf, 0.2f * sf, Color.rgb(255, 224, 130), true)
        }

        // پتہ (ایک ہی لائن، بڑا اور موٹا؛ لمبا ہو تو پاکستان/سندھ/ڈویژن ہٹتے ہیں)
        val addrY = if (digital) 0.655f else 0.625f
        val picked = pickAddress(addr, nf, 0.72f * sf, 0.058f * sf, 0.045f * sf)
        drawCentered(cv, picked.first, c0, addrY * sf, picked.second, pri, false, nf, 0.03f)

        // اگلی نماز
        if (calc.valid) {
            val st2 = calc.status(now)
            val nextText = PRAYERS[st2.nextIndex] + "  " + f12(st2.nextMinute)
            val nextY = if (digital) 0.765f else 0.745f
            drawCentered(cv, nextText, c0, nextY * sf, 0.054f * sf, pri, true)
        }

        return bmp
    }
}
