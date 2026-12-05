package nl.tader.memo

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Process-local presentation state; recording and all file operations stay on the worker. */
internal object MemoStatus {
 enum class Phase { IDLE, STARTING, RECORDING, STOPPING, ERROR }
 data class State(val phase: Phase = Phase.IDLE, val startedAt: Long = 0, val error: String = "")
 private val main = Handler(Looper.getMainLooper())
 @Volatile var state = State(); private set
 private val listeners = mutableSetOf<(State) -> Unit>()
 fun observe(listener: (State) -> Unit) { listeners.add(listener); listener(state) }
 fun remove(listener: (State) -> Unit) { listeners.remove(listener) }
 fun publish(next: State) { state = next; main.post { if (state == next) listeners.toList().forEach { it(next) } } }
}

internal object MemoFiles {
 fun directory(context: Context) = File(context.filesDir, "voice-memos")
 fun recordings(context: Context): List<File> = directory(context).listFiles()?.filter { it.isFile && (it.name.endsWith(".m4a") || it.name.endsWith(".partial")) }?.sortedByDescending { it.lastModified() }.orEmpty()
 fun newPartial(context: Context): File { val dir = directory(context); check(dir.isDirectory || dir.mkdirs()); return File(dir, "${System.currentTimeMillis()}-${UUID.randomUUID()}.partial") }
 fun finish(partial: File): File { val done = File(partial.parentFile, partial.name.removeSuffix(".partial") + ".m4a"); check(partial.renameTo(done)) { "memo_save_failed" }; return done }
}

class MemoRecordingService : Service() {
 companion object {
  const val ACTION_TOGGLE = "nl.tader.memo.TOGGLE"
  const val ACTION_STOP = "nl.tader.memo.STOP"
  private const val CHANNEL = "voice-memo-recording"
  private const val NOTIFICATION = 7194
  fun toggle(context: Context) { context.startForegroundService(Intent(context, MemoRecordingService::class.java).setAction(ACTION_TOGGLE)) }
 }
 private val main = Handler(Looper.getMainLooper())
 private val worker = Executors.newSingleThreadExecutor()
 private var recorder: MediaRecorder? = null
 private var partial: File? = null
 private var wakeLock: android.os.PowerManager.WakeLock? = null
 @Volatile private var latestStartId = 0
 override fun onBind(intent: Intent?): IBinder? = null
 override fun onCreate() { super.onCreate(); createChannel() }
 override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
  val action = intent?.action
  latestStartId = startId
  if (action != ACTION_TOGGLE && action != ACTION_STOP) { stopSelf(startId); return START_NOT_STICKY }
  try {
   val notification = notification()
   if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(NOTIFICATION, notification)
  } catch (_: Exception) { MemoAlerts.failure(this, "foreground_unavailable"); stopSelf(startId); return START_NOT_STICKY }
  worker.execute {
   if (action == ACTION_STOP || recorder != null) stopRecording(startId) else startRecording(startId)
  }
  return START_NOT_STICKY
 }
 @Suppress("DEPRECATION", "WakelockTimeout") private fun startRecording(startId: Int) {
  MemoStatus.publish(MemoStatus.State(MemoStatus.Phase.STARTING))
  if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { fail("microphone_permission", startId); return }
  var next: MediaRecorder? = null; var file: File? = null
  try {
   file = MemoFiles.newPartial(this)
   wakeLock = getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "$packageName:voice-memo").apply { acquire() }
   next = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
   next.setOnErrorListener { failed, _, _ ->
    try { worker.execute { if (recorder === failed) {
     recorder = null; partial = null; try { failed.release() } catch (_: Exception) {}; releaseWakeLock()
     MemoAlerts.failure(this, "record_interrupted"); stopWhenIdle(latestStartId)
    } } } catch (_: java.util.concurrent.RejectedExecutionException) { /* Service is already shutting down. */ }
   }
   next.setAudioSource(MediaRecorder.AudioSource.MIC); next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
   next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); next.setAudioEncodingBitRate(96000); next.setAudioSamplingRate(44100)
   next.setOutputFile(file.absolutePath); next.prepare(); next.start()
   recorder = next; partial = file
   MemoStatus.publish(MemoStatus.State(MemoStatus.Phase.RECORDING, SystemClock.elapsedRealtime()))
  } catch (_: Exception) { try { next?.release() } catch (_: Exception) {}; releaseWakeLock(); file?.delete(); fail("record_start_failed", startId) }
 }
 private fun stopRecording(startId: Int, closeService: Boolean = true) {
  val current = recorder
  if (current == null) { if (closeService) stopWhenIdle(startId); return }
  MemoStatus.publish(MemoStatus.State(MemoStatus.Phase.STOPPING))
  val file = partial; recorder = null; partial = null
  var error = ""
  try { current.stop(); if (file != null) MemoFiles.finish(file) } catch (_: Exception) { error = "record_save_failed" }
  finally { try { current.release() } catch (_: Exception) {}; releaseWakeLock() }
  if (error.isEmpty()) MemoStatus.publish(MemoStatus.State()) else MemoAlerts.failure(this, error)
  if (closeService) stopWhenIdle(startId)
 }
 private fun fail(code: String, startId: Int) { MemoAlerts.failure(this, code); stopWhenIdle(startId) }
 private fun releaseWakeLock() { wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null }
 private fun stopWhenIdle(startId: Int) { main.post { if (stopSelfResult(startId)) { @Suppress("DEPRECATION") stopForeground(true) } } }
 override fun onDestroy() { worker.execute { stopRecording(0, closeService = false) }; worker.shutdown(); super.onDestroy() }
 private fun createChannel() {
  val channel = NotificationChannel(CHANNEL, "Voice memo recording", NotificationManager.IMPORTANCE_LOW).apply { enableLights(true); lightColor = Color.RED; description = "Recording status and stop control" }
  getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
 }
 private fun notification(): Notification {
  val stop = PendingIntent.getService(this, 1, Intent(this, MemoRecordingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val launch = packageManager.getLaunchIntentForPackage(packageName)?.putExtra("app", "Memo")
  val open = launch?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
  return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now)
   .setContentTitle(if (resources.configuration.locales[0].language == "nl") "Memo wordt opgenomen" else "Recording voice memo")
   .setContentText(if (resources.configuration.locales[0].language == "nl") "Tik om te openen of stop de opname." else "Tap to open or stop the recording.")
   .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setLights(Color.RED, 500, 1200)
   .addAction(Notification.Action.Builder(null, if (resources.configuration.locales[0].language == "nl") "Stoppen" else "Stop", stop).build()).build()
 }
}
