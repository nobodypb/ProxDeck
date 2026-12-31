package de.proxdeck

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import java.util.Date

class HealthWidget:AppWidgetProvider() {
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray) { c.updateWidget() }
}

internal fun Context.updateWidget() {
    val manager=AppWidgetManager.getInstance(this)
    val ids=manager.getAppWidgetIds(ComponentName(this,HealthWidget::class.java))
    if(ids.isEmpty())return
    val current=watchConfig("result")
    val time=current?.optLong("time") ?: 0L
    val label=when {
        current==null -> "Hintergrundprüfung öffnen"
        System.currentTimeMillis()-time>2700000L -> "Veraltet · "+current.str("summary")
        else -> current.str("summary")
    }
    val view=RemoteViews(packageName,R.layout.health_widget)
    view.setTextViewText(R.id.summary,label)
    view.setTextViewText(R.id.stamp,if(time==0L)"Mehr → Hintergrundprüfung" else
        "Stand "+java.text.DateFormat.getDateTimeInstance(3,3).format(Date(time)))
    view.setOnClickPendingIntent(R.id.dashboard,PendingIntent.getActivity(this,1,
        Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE))
    manager.updateAppWidget(ids,view)
}
