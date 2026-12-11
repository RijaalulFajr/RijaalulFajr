package com.rijaalulfajr.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        draw(context, appWidgetManager, appWidgetIds)
        schedule(context)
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
            }
            ACTION_TOGGLE -> {
                val prefs = context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
                val cur = prefs.getString("mode", "analog")
                prefs.edit()
                    .putString("mode", if (cur == "digital") "analog" else "digital")
                    .apply()
                refresh(context)
            }
        }
    }

    companion object {
        const val ACTION_TICK = "com.rijaalulfajr.app.WIDGET_TICK"
        const val ACTION_TOGGLE = "com.rijaalulfajr.app.WIDGET_TOGGLE"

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

        fun schedule(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val next = (System.currentTimeMillis() / 60000L + 1) * 60000L
            am.setAndAllowWhileIdle(AlarmManager.RTC, next, tickIntent(context))
        }

        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ClockWidget::class.java))
            if (ids.isNotEmpty()) draw(context, mgr, ids)
        }

        private fun draw(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val bmp = FaceRenderer.render(context)
            val prefs = context.getSharedPreferences("rjl", Context.MODE_PRIVATE)
            val digital = prefs.getString("mode", "analog") == "digital"
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_clock)
                views.setImageViewBitmap(R.id.face, bmp)
                views.setViewVisibility(
                    R.id.analog,
                    if (digital) View.GONE else View.VISIBLE
                )
                val open = Intent(context, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    context, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                views.setOnClickPendingIntent(R.id.toggle, toggleIntent(context))
                mgr.updateAppWidget(id, views)
            }
        }
    }
}
