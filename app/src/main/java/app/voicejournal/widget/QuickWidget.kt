package app.voicejournal.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.voicejournal.MainActivity
import app.voicejournal.R
import app.voicejournal.checkin.CheckIns

/**
 * Home-screen widget with two buttons: Record opens the app already recording,
 * Check in opens the check-in form. Both go through MainActivity, so the
 * fingerprint lock still applies and Android lets the mic start (a recording
 * can't start from the background).
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_quick).apply {
            setOnClickPendingIntent(R.id.widget_record, open(context, 30, ACTION_RECORD))
            setOnClickPendingIntent(R.id.widget_checkin, open(context, 31, CheckIns.ACTION_CHECK_IN))
        }
        manager.updateAppWidget(ids, views)
    }

    private fun open(context: Context, code: Int, action: String): PendingIntent = PendingIntent.getActivity(
        context, code,
        Intent(context, MainActivity::class.java).setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_RECORD = "app.voicejournal.RECORD"
    }
}
