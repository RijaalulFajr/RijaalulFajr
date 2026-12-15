package com.rijaalulfajr.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.util.Calendar

class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
            .edit().putBoolean("ram_shown", false).apply()
        draw(context, appWidgetManager, appWidgetIds)
        schedule(context)
        trySync(context)
    }

    override fun onEnabled(context: Context) {
        schedule(context)
    }

    override fun onDisabled(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(tickIntent(context))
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
                val cur = prefs.getString("mode", "analog")
                if (cur == "digital") {
                    // اینالاگ ← ڈیجیٹل ← رمضان ← اینالاگ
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
        }
    }

    companion object {
        const val ACTION_TICK = "com.rijaalulfajr.app.WIDGET_TICK"
        const val ACTION_TOGGLE = "com.rijaalulfajr.app.WIDGET_TOGGLE"
        const val ACTION_AD_DISMISS = "com.rijaalulfajr.app.WIDGET_AD_DISMISS"
        const val ACTION_RAM_DISMISS = "com.rijaalulfajr.app.WIDGET_RAM_DISMISS"

        private fun tickIntent(context: Context): PendingIntent {
            val i = Intent(context, ClockWidget::class.java).setAction(ACTION_TICK)
            return PendingIntent.getBroadcast(
                context, 7, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun toggleIntent(context: Context): PendingIntent {
            val i = Intent(context, ClockWidget::class.java).setAction(ACTION_TOGGLE)
            return PendingIntent.getBroadcast(
                context, 8, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun dismissIntent(context: Context): PendingIntent {
            val i = Intent(context, ClockWidget::class.java).setAction(ACTION_AD_DISMISS)
            return PendingIntent.getBroadcast(
                context, 10, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun ramDismissIntent(context: Context): PendingIntent {
            val i = Intent(context, ClockWidget::class.java).setAction(ACTION_RAM_DISMISS)
            return PendingIntent.getBroadcast(
                context, 12, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun schedule(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val next = (System.currentTimeMillis() / 60000L + 1) * 60000L + 500L
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tickIntent(context))
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, next, tickIntent(context))
            }
        }

        // اشتہار ختم ہونے کے وقت گھڑی واپس لانے کا الارم
        fun scheduleAt(context: Context, at: Long) {
            alarmAt(context, 9, at)
        }

        // رمضان صفحے کی تبدیلی (شروع، ختم، واپسی) کا الارم
        fun scheduleRamAt(context: Context, at: Long) {
            alarmAt(context, 11, at)
        }

        private fun alarmAt(context: Context, code: Int, at: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val i = Intent(context, ClockWidget::class.java).setAction(ACTION_TICK)
            val pi = PendingIntent.getBroadcast(
                context, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at + 300L, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            }
        }

        // ہر 15 منٹ بعد ایڈمن کا ڈیٹا دیکھنا (بدلا ہو تو ہی ڈاؤنلوڈ)
        private fun trySync(context: Context) {
            val sp = context.getSharedPreferences("rjl_ads", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - sp.getLong("checked", 0L) < 15 * 60 * 1000L) return
            Thread {
                try {
                    AdStore.sync(context.applicationContext)
                } catch (e: Exception) {
                }
                refresh(context.applicationContext)
            }.start()
        }

        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ClockWidget::class.java))
            if (ids.isNotEmpty()) draw(context, mgr, ids)
        }

        private fun draw(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val prefs = context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
            val digital = prefs.getString("mode", "analog") == "digital"

            val now = Calendar.getInstance()
            val ram = RamStore.state(context, now)
            // رمضان کی کھڑکی میں اشتہار نہیں آئے گا
            val adIdx = if (ram == null && !RamStore.inWindow(context, now)) AdStore.tick(context) else -1
            val bmp = if (ram == null) FaceRenderer.render(context) else null
            val adBmp = if (adIdx >= 0) AdStore.bitmap(context, adIdx) else null
            val ramBmp = if (ram != null) RamStore.bitmap(context, ram) else null
            val ramOn = ram != null && ramBmp != null
            val ramChanged = ramOn != prefs.getBoolean("ram_shown", false)

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_clock)
                if (bmp != null) views.setImageViewBitmap(R.id.face, bmp)
                views.setViewVisibility(
                    R.id.analog,
                    if (digital || ram != null) View.GONE else View.VISIBLE
                )

                if (ram != null && ramBmp != null) {
                    val has = ram.msg.isNotEmpty()
                    views.setImageViewBitmap(R.id.ram_bg, ramBmp)
                    views.setViewVisibility(R.id.ram_a, if (has) View.VISIBLE else View.GONE)
                    views.setViewVisibility(R.id.ram_b, if (has) View.GONE else View.VISIBLE)
                    val base = SystemClock.elapsedRealtime() + ram.leftMs
                    for (cid in intArrayOf(R.id.ram_chrono, R.id.ram_chrono_big)) {
                        views.setTextColor(cid, Color.rgb(255, 224, 130))
                        views.setChronometerCountDown(cid, true)
                        views.setChronometer(cid, base, null, true)
                    }
                    views.setOnClickPendingIntent(R.id.ram_page, ramDismissIntent(context))
                    if (ramChanged) views.setDisplayedChild(R.id.ram, 1)
                } else {
                    if (ramChanged) views.setDisplayedChild(R.id.ram, 0)
                }

                if (adBmp != null) {
                    views.setImageViewBitmap(R.id.ad, adBmp)
                    views.setViewVisibility(R.id.ad, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.ad, dismissIntent(context))
                } else {
                    views.setViewVisibility(R.id.ad, View.GONE)
                }

                val open = Intent(context, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                views.setOnClickPendingIntent(R.id.toggle, toggleIntent(context))
                mgr.updateAppWidget(id, views)
            }
            prefs.edit().putBoolean("ram_shown", ramOn).apply()
            RamStore.scheduleNext(context)
        }
    }
}
