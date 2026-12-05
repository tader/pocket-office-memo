package nl.tader.memo

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.content.Intent
import android.content.ComponentName
import android.provider.Settings
import android.widget.Toast

/** Only a visible user action may request the microphone and start recording. */
class MemoPermissionActivity : Activity() {
 override fun onCreate(state: Bundle?) { super.onCreate(state)
  if (state != null) return
  if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) proceed()
  else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7195)
 }
 @Deprecated("Android runtime permission callback")
 override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, grants: IntArray) {
  super.onRequestPermissionsResult(request, permissions, grants)
  if (request == 7195 && grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) proceed()
  else { Toast.makeText(this, if (resources.configuration.locales[0].language == "nl") "Microfoontoegang is nodig voor een opname." else "Microphone access is needed to record.", Toast.LENGTH_LONG).show(); finish() }
 }
 private fun proceed() {
  if (intent?.getBooleanExtra("side-setup", false) == true) {
   getSharedPreferences("memo-settings", 0).edit().putBoolean("side-button", true).apply()
   packageManager.setComponentEnabledSetting(ComponentName(this, "nl.tader.memo.MemoVoiceSearchActivity"), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
   try {
    startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
   } catch (_: Exception) { Toast.makeText(this, "Open Android assistant settings to select Memo.", Toast.LENGTH_LONG).show() }
  } else try { MemoRecordingService.toggle(this) } catch (_: Exception) { MemoAlerts.failure(this, "foreground_unavailable") }
  finish()
 }
}
