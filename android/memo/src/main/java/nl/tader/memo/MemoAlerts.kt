package nl.tader.memo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context

/** Keep a failed background recording visible even when the workspace is closed. */
internal object MemoAlerts {
 fun failure(context: Context, code: String) {
  MemoStatus.publish(MemoStatus.State(MemoStatus.Phase.ERROR, error = code))
  try {
   val manager = context.getSystemService(NotificationManager::class.java)
   val channel = "voice-memo-errors"
   manager.createNotificationChannel(NotificationChannel(channel, "Voice memo problems", NotificationManager.IMPORTANCE_DEFAULT))
   val language = context.getSharedPreferences("global", 0).getString("language", "system")
   val dutch = language == "nl" || language == "system" && context.resources.configuration.locales[0].language == "nl"
   val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.putExtra("app", "Memo")?.let {
    PendingIntent.getActivity(context, 7197, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   }
   manager.notify(7197, Notification.Builder(context, channel).setSmallIcon(android.R.drawable.stat_notify_error)
    .setContentTitle(if (dutch) "Opname niet beschikbaar" else "Recording unavailable")
    .setContentText(if (dutch) "Open Memo om de opname en microfoontoegang te controleren." else "Open Memo to check the recording and microphone access.")
    .setContentIntent(open).setAutoCancel(true).build())
  } catch (_: Exception) { /* The workspace still reports the failure when opened. */ }
 }
}
