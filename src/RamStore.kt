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
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

object RamStore {

    class State(
        val type: Char,
        val atMin: Int,
        val leftMs: Long,
        val forced: Boolean,
        val msgS: String,
        val msgB: String
    ) {
        val msg: String
            get() = if (msgS.isNotEmpty() && msgB.isNotEmpty()) msgB + "\n" + msgS else msgS + msgB
    }

    private class Win(val type: Char, val startSec: Int, val endSec: Int)

    private class Ln(val s: String, val face: Typeface, val k: Float)

    private const val P = "rjl_ads"
    private const val HOLD_MS = 15000L
    private const val FORCE_MS = 30000L

    // last 5 minutes: page stays on, touch shows clock for 2 seconds only
    private const val LAST_SEC = 300
    private const val LAST_HOLD_MS = 2000L

    private var nast: Typeface? = null
    private var sche: Typeface? = null

    private fun sp(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    // admin on/off switch for ramadan page
    private fun on(ctx: Context): Boolean = sp(ctx).getBoolean("ramOn", true)

    // admin on/off switch for countdown
    fun countdownOn(ctx: Context): Boolean = sp(ctx).getBoolean("ramCd", true)

    private fun load(ctx: Context, id: Int): Typeface {
        return try {
            ctx.resources.getFont(id)
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
    }

    private fun font(ctx: Context): Typeface {
        nast?.let { return it }
        val t = load(ctx, R.font.nastaleeq)
        nast = t
        return t
    }

    private fun fontSche(ctx: Context): Typeface {
        sche?.let { return it }
        val t = load(ctx, R.font.scheherazade)
        sche = t
        return t
    }

    private fun f12(m: Int): String {
        val mm = ((m % 1440) + 1440) % 1440
        val h = (mm / 60) % 12
        val hh = if (h == 0) 12 else h
        return String.format(Locale.US, "%02d:%02d", hh, mm % 60)
    }

    // [sehri end, iftar] in minutes (fajr - 10, maghrib)
    private fun times(ctx: Context, now: Calendar): IntArray? {
        val pr = ctx.getSharedPreferences("rjl", Context.MODE_PRIVATE)
        val lat = pr.getString("lat", null)?.toDoubleOrNull() ?: 24.8607
        val lon = pr.getString("lon", null)?.toDoubleOrNull() ?: 67.0011
        val calc = PrayerCalc.forDay(lat, lon, now, 20, 10, 15)
        if (!calc.valid) return null
        return intArrayOf(calc.fajr - 10, calc.maghrib)
    }

    // is today inside the admin ramadan dates
    private fun inRange(ctx: Context, now: Calendar): Boolean {
        if (sp(ctx).getBoolean("ramDaily", false)) return true
        return try {
            val ymd = ymdOf(now)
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

    private fun ymdOf(now: Calendar): String {
        return String.format(
            Locale.US, "%04d-%02d-%02d",
            now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun midnight(now: Calendar): Long {
        val b = now.clone() as Calendar
        b.set(Calendar.HOUR_OF_DAY, 0)
        b.set(Calendar.MINUTE, 0)
        b.set(Calendar.SECOND, 0)
        b.set(Calendar.MILLISECOND, 0)
        return b.timeInMillis
    }

    // two windows: last ramSeh / ramIft minutes
    private fun windows(ctx: Context, t: IntArray): Array<Win> {
        val a = sp(ctx)
        val ls = a.getInt("ramSeh", 60)
        val li = a.getInt("ramIft", 120)
        return arrayOf(
            Win('s', t[0] * 60 - ls * 60, t[0] * 60),
            Win('i', t[1] * 60 - li * 60, t[1] * 60)
        )
    }

    // inside a window: end second of current pulse, or -1 if page should be hidden
    private fun pulseEndSec(ctx: Context, w: Win, sec: Int): Int {
        if (sec >= w.endSec - LAST_SEC) return w.endSec
        val a = sp(ctx)
        val gap = a.getInt("ramGap", 10)
        if (gap <= 0) return w.endSec
        val show = maxOf(10, a.getInt("ramShow", 60))
        val cycle = show + gap * 60
        val off = sec - w.startSec
        if (off < 0) return -1
        val ph = off % cycle
        if (ph >= show) return -1
        return minOf(w.startSec + (off / cycle) * cycle + show, w.endSec)
    }

    // pick one admin message (dated beats always-on)
    private fun pickMsg(arr: JSONArray, ymd: String, ty: String): String {
        var b: String? = null
        var c: String? = null
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val tx = m.optString("text", "")
            if (tx.trim().isEmpty()) continue
            val mt = m.optString("type", "")
            val kind = if (mt == "s" || mt == "i") mt else "both"
            if (kind != ty) continue
            val f = m.optString("from", "")
            val o = m.optString("to", "")
            if ((f.isNotEmpty() && ymd < f) || (o.isNotEmpty() && ymd > o)) continue
            if (f.isNotEmpty() || o.isNotEmpty()) {
                if (b == null) b = tx
            } else if (c == null) {
                c = tx
            }
        }
        return b ?: c ?: ""
    }

    // first: sehri/iftar message (roza dua), second: both message (ashra dua)
    private fun message(ctx: Context, now: Calendar, type: Char): Pair<String, String> {
        val arr = try {
            JSONArray(sp(ctx).getString("ramMsgs", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val ymd = ymdOf(now)
        val m1 = pickMsg(arr, ymd, type.toString()).trim()
        val m2 = pickMsg(arr, ymd, "both").trim()
        return Pair(m1, m2)
    }

    // inside ramadan dates and window (used to stop ads)
    fun inWindow(ctx: Context, now: Calendar): Boolean {
        if (!on(ctx)) return false
        val t = times(ctx, now) ?: return false
        if (!inRange(ctx, now)) return false
        val sec = now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60 + now.get(Calendar.SECOND)
        for (w in windows(ctx, t)) {
            if (sec >= w.startSec && sec < w.endSec) return true
        }
        return false
    }

    // state to show now, or null
    fun state(ctx: Context, now: Calendar): State? {
        if (!on(ctx)) return null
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
            val m = message(ctx, now, type)
            return State(type, at, left, true, m.first, m.second)
        }

        if (!inRange(ctx, now)) return null
        for (w in windows(ctx, t)) {
            if (sec >= w.startSec && sec < w.endSec) {
                if (pulseEndSec(ctx, w, sec) < 0) return null
                val left = (w.endSec - sec).toLong() * 1000L - ms
                val m = message(ctx, now, w.type)
                return State(w.type, w.endSec / 60, left, false, m.first, m.second)
            }
        }
        return null
    }

    // half-circle button: show ramadan page for 30 seconds (not when switched off)
    fun startForce(ctx: Context) {
        if (!on(ctx)) return
        val now = System.currentTimeMillis()
        sp(ctx).edit().putLong("ram_force", now + FORCE_MS).putLong("ram_hold", 0L).apply()
        ClockWidget.scheduleRamAt(ctx, now + FORCE_MS)
    }

    // how long the clock stays after a touch
    private fun holdUntil(ctx: Context, now: Calendar): Long {
        val nowMs = now.timeInMillis
        val a = sp(ctx)
        val t = times(ctx, now) ?: return nowMs + HOLD_MS
        val sec = now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60 + now.get(Calendar.SECOND)
        for (w in windows(ctx, t)) {
            if (sec >= w.startSec && sec < w.endSec) {
                if (sec >= w.endSec - LAST_SEC) return nowMs + LAST_HOLD_MS
                if (a.getInt("ramGap", 10) <= 0) return nowMs + HOLD_MS
                val e = pulseEndSec(ctx, w, sec)
                if (e > 0) return midnight(now) + minOf(e, w.endSec - LAST_SEC) * 1000L
            }
        }
        return nowMs + HOLD_MS
    }

    // touch on the page
    fun dismiss(ctx: Context) {
        val a = sp(ctx)
        val nowC = Calendar.getInstance()
        val now = nowC.timeInMillis
        if (a.getLong("ram_force", 0L) > now) {
            a.edit().putLong("ram_force", 0L).apply()
        } else {
            val until = holdUntil(ctx, nowC)
            a.edit().putLong("ram_hold", until).apply()
            ClockWidget.scheduleRamAt(ctx, until)
        }
    }

    // alarm for the next change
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
            if (t != null && on(ctx) && inRange(ctx, now)) {
                val b = midnight(now)
                val gap = a.getInt("ramGap", 10)
                val show = maxOf(10, a.getInt("ramShow", 60))
                for (w in windows(ctx, t)) {
                    cand(b + w.startSec * 1000L)
                    cand(b + w.endSec * 1000L)
                    cand(b + (w.endSec - LAST_SEC) * 1000L)
                    if (gap > 0) {
                        val cycle = show + gap * 60
                        var s = w.startSec
                        while (s < w.endSec) {
                            cand(b + s * 1000L)
                            cand(b + minOf(s + show, w.endSec) * 1000L)
                            s += cycle
                        }
                    }
                }
            }
            if (best != Long.MAX_VALUE) ClockWidget.scheduleRamAt(ctx, best)
        } catch (e: Exception) {
        }
    }

    // title, time, label: black outline first, then colored text
    private fun text(
        c: Canvas, s: String, cx: Float, cy: Float, size: Float,
        color: Int, face: Typeface, thick: Float
    ) {
        val fm0 = Paint()
        fm0.textSize = size
        fm0.typeface = face
        val fm = fm0.fontMetrics
        val y = cy - (fm.ascent + fm.descent) / 2f

        val o = TextPaint(Paint.ANTI_ALIAS_FLAG)
        o.textSize = size
        o.textAlign = Paint.Align.CENTER
        o.typeface = face
        o.style = Paint.Style.STROKE
        o.strokeJoin = Paint.Join.ROUND
        o.strokeWidth = size * 0.18f
        o.color = Color.argb(235, 0, 0, 0)
        c.drawText(s, cx, y, o)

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
        c.drawText(s, cx, y, p)
    }

    // arabic (with harakat) or urdu? same test as the app
    private fun isArabic(s: String): Boolean {
        var h = 0
        var l = 0
        for (ch in s) {
            val c = ch.code
            if (c in 0x064B..0x0652 || c == 0x0670) h++
            if (c in 0x0621..0x064A || c in 0x0671..0x06D3) l++
        }
        return h >= 4 && h > l * 0.3
    }

    // head = true: first line is a small heading (only when more than one line)
    private fun addLines(
        out: ArrayList<Ln>, s: String, arabic: Typeface, urdu: Typeface, head: Boolean
    ) {
        val parts = ArrayList<String>()
        for (l in s.split("\n")) {
            val t = l.trim()
            if (t.isNotEmpty()) parts.add(t)
        }
        for (i in parts.indices) {
            val t = parts[i]
            val k = if (head && parts.size > 1 && i == 0) 0.78f else 1f
            out.add(Ln(t, if (isArabic(t)) arabic else urdu, k))
        }
    }

    // countdown on: ashra dua on top, roza dua below, clear of the label
    private fun drawMsg(c: Canvas, lines: ArrayList<Ln>, sf: Float) {
        if (lines.isEmpty()) return
        val l = 0.08f * sf
        val r = 0.92f * sf
        val top = 0.335f * sf
        val bot = 0.625f * sf
        val w = (r - l).toInt()
        val hBox = bot - top

        val paints = ArrayList<TextPaint>()
        for (ln in lines) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
            p.typeface = ln.face
            p.strokeJoin = Paint.Join.ROUND
            paints.add(p)
        }

        fun build(sz: Float): ArrayList<StaticLayout> {
            val out = ArrayList<StaticLayout>()
            for (i in lines.indices) {
                val p = paints[i]
                p.textScaleX = 1f
                p.textSize = sz * lines[i].k
                val s = lines[i].s
                val w0 = p.measureText(s)
                if (w0 > 0f && w0 < 0.88f * w) {
                    p.textScaleX = minOf(1.12f, 0.88f * w / w0)
                }
                out.add(
                    StaticLayout.Builder.obtain(s, 0, s.length, p, w)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setIncludePad(false)
                        .setLineSpacing(0f, 0.95f)
                        .build()
                )
            }
            return out
        }

        fun total(ls: ArrayList<StaticLayout>): Int {
            var t = 0
            for (x in ls) t += x.height
            return t
        }

        var size = 0.085f * sf
        val minS = 0.018f * sf
        var lays = build(size)
        while (total(lays) > hBox * 0.95f && size > minS) {
            size -= 0.002f * sf
            lays = build(size)
        }

        c.save()
        c.clipRect(l - 8f, top - 8f, r + 8f, bot + 8f)
        var y = top + maxOf(0f, hBox - total(lays))
        for (lay in lays) {
            c.save()
            c.translate(l, y)
            val p = lay.paint
            p.style = Paint.Style.STROKE
            p.strokeWidth = p.textSize * 0.20f
            p.color = Color.BLACK
            lay.draw(c)
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = p.textSize * 0.035f
            p.color = Color.WHITE
            lay.draw(c)
            c.restore()
            y += lay.height
        }
        c.restore()
    }

    // countdown off: ashra dua fills the circle, inside the border
    private fun drawRound(c: Canvas, msg: String, sf: Float, arabic: Typeface, urdu: Typeface) {
        val paras = ArrayList<Pair<List<String>, Typeface>>()
        for (line in msg.split("\n")) {
            val words = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isNotEmpty()) paras.add(Pair(words, if (isArabic(line)) arabic else urdu))
        }
        if (paras.isEmpty()) return

        val wide = 0.9f * sf
        val c0 = sf / 2f
        val r = 0.86f * c0
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
        p.textAlign = Paint.Align.CENTER
        p.strokeJoin = Paint.Join.ROUND

        var s = wide * 0.2f
        while (s >= wide * 0.015f) {
            val lh = s * 2.1f
            val max = (2f * r * 0.94f / lh).toInt()
            for (n in 1..max) {
                val out = ArrayList<Pair<String, Typeface>>()
                var pi = 0
                var wi = 0
                for (i in 0 until n) {
                    val y = abs((i - (n - 1) / 2f) * lh) + lh * 0.4f
                    val wd = if (y < r) 2f * sqrt(r * r - y * y) * 0.94f else 0f
                    var t = ""
                    var face = urdu
                    if (pi < paras.size) {
                        val words = paras[pi].first
                        face = paras[pi].second
                        p.typeface = face
                        p.textSize = s
                        while (wi < words.size) {
                            val q = if (t.isEmpty()) words[wi] else t + " " + words[wi]
                            if (p.measureText(q) > wd) break
                            t = q
                            wi++
                        }
                        if (wi >= words.size) {
                            pi++
                            wi = 0
                        }
                    }
                    out.add(Pair(t, face))
                }
                if (pi >= paras.size) {
                    for (i in out.indices) {
                        p.typeface = out[i].second
                        p.textSize = s
                        val fm = p.fontMetrics
                        val y = c0 + (i - (n - 1) / 2f) * lh - (fm.ascent + fm.descent) / 2f
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = s * 0.20f
                        p.color = Color.BLACK
                        c.drawText(out[i].first, c0, y, p)
                        p.style = Paint.Style.FILL_AND_STROKE
                        p.strokeWidth = s * 0.035f
                        p.color = Color.WHITE
                        c.drawText(out[i].first, c0, y, p)
                    }
                    return
                }
            }
            s -= wide * 0.003f
        }
    }

    // round image of the ramadan page (widget draws the countdown on top)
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

        // very light dark veil (the text has its own black outline)
        p.style = Paint.Style.FILL
        p.color = Color.argb(35, 0, 0, 0)
        cv.drawCircle(c0, c0, 0.99f * c0, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.08f * c0
        p.color = Color.rgb(233, 231, 223)
        cv.drawCircle(c0, c0, 0.95f * c0, p)
        p.strokeWidth = 2f
        p.color = Color.argb(70, 0, 0, 0)
        cv.drawCircle(c0, c0, 0.91f * c0, p)

        if (!countdownOn(ctx)) {
            drawRound(cv, st.msgB, sf, fontSche(ctx), nf)
            return bmp
        }

        val white = Color.WHITE
        val title = if (st.type == 's') "انتہائے سحر" else "وقت افطار"

        // locked layout: same place with or without a dua
        text(cv, title, c0, 0.165f * sf, 0.088f * sf, white, nf, 0.02f)
        text(cv, f12(st.atMin), c0, 0.295f * sf, 0.125f * sf, white, Typeface.DEFAULT_BOLD, 0f)
        val lines = ArrayList<Ln>()
        addLines(lines, st.msgB, fontSche(ctx), nf, true)
        addLines(lines, st.msgS, fontSche(ctx), nf, false)
        drawMsg(cv, lines, sf)
        text(cv, "باقی وقت", c0, 0.690f * sf, 0.05f * sf, white, nf, 0.02f)
        return bmp
    }
}

// END
