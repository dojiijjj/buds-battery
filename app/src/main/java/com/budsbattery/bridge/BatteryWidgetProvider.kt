package com.budsbattery.bridge

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

class BatteryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = context.getSharedPreferences("airpods_battery", Context.MODE_PRIVATE)
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.battery_widget)
            views.setTextViewText(R.id.left_value, prefs.getString("left", "--") ?: "--")
            views.setTextViewText(R.id.right_value, prefs.getString("right", "--") ?: "--")
            views.setTextViewText(R.id.case_value, prefs.getString("case", "--") ?: "--")
            views.setTextViewText(R.id.widget_status, prefs.getString("status", "에어팟 신호 대기 중") ?: "에어팟 신호 대기 중")
            manager.updateAppWidget(id, views)
        }
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidgetProvider::class.java))
            if (ids.isNotEmpty()) BatteryWidgetProvider().onUpdate(context, manager, ids)
        }
    }
}