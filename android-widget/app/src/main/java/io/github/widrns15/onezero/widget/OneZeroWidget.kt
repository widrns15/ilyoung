package io.github.widrns15.onezero.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class OneZeroWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
        schedule(context)
        refreshNow(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        render(context, manager, intArrayOf(id))
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    companion object {
        private const val PERIODIC = "onezero-refresh"
        private const val ONCE = "onezero-refresh-now"
        private const val MAX_ROWS = 6

        private val rowIds = intArrayOf(R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5, R.id.row6)
        private val whenIds = intArrayOf(R.id.when1, R.id.when2, R.id.when3, R.id.when4, R.id.when5, R.id.when6)
        private val titleIds = intArrayOf(R.id.title1, R.id.title2, R.id.title3, R.id.title4, R.id.title5, R.id.title6)

        /** Every 30 minutes on any network, like the iPhone widget's refreshAfterDate. */
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun refreshNow(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RefreshWorker>().build())
        }

        fun renderAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, OneZeroWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val feed = FeedStore.cached(context)
            val today = LocalDate.now()
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget)
                val dday = feed?.ddayToday()
                views.setTextViewText(R.id.dday, if (dday != null) "💞 D+$dday" else "")

                // As many rows as the widget is tall: header ~40dp, a row ~22dp.
                val heightDp = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                val rows = ((heightDp - 44) / 22).coerceIn(1, MAX_ROWS)
                val events = feed?.upcoming(today).orEmpty().take(rows)

                views.setViewVisibility(R.id.empty, if (events.isEmpty()) View.VISIBLE else View.GONE)
                views.setTextViewText(
                    R.id.empty,
                    if (feed == null) "앱을 열어 피드 주소를 넣어 주세요" else "다가오는 일정이 없어요",
                )
                for (i in 0 until MAX_ROWS) {
                    val e = events.getOrNull(i)
                    views.setViewVisibility(rowIds[i], if (e != null) View.VISIBLE else View.GONE)
                    if (e != null) {
                        views.setTextViewText(whenIds[i], e.label(today))
                        views.setTextViewText(titleIds[i], (if (e.recurring) "🔁 " else "") + e.title)
                    }
                }
                views.setOnClickPendingIntent(R.id.root, tapIntent(context))
                manager.updateAppWidget(id, views)
            }
        }

        /** Opens the 1+0 PWA (an installed PWA takes links in its scope); without an address, setup. */
        private fun tapIntent(context: Context): PendingIntent {
            val app = FeedStore.appUrl(context)
            val intent = if (app != null) {
                Intent(Intent.ACTION_VIEW, Uri.parse(app))
            } else {
                Intent(context, MainActivity::class.java)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

/** Fetches the feed and redraws every widget; a failed fetch keeps the last good data on screen. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ok = runCatching { FeedStore.refresh(applicationContext) }.isSuccess
        OneZeroWidget.renderAll(applicationContext)
        if (ok) Result.success() else Result.retry()
    }
}
