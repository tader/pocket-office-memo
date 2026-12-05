package nl.tader.memo

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent

/** Handles system-only assistant and hands-free voice search invocations after opt-in. */
class MemoAssistActivity : Activity() {
 private var invoked = false
 override fun onCreate(state: Bundle?) { super.onCreate(state); if (state != null) finish() }
 override fun onResume() { super.onResume(); if (invoked) return; invoked = true
  val selected = Settings.Secure.getString(contentResolver, "assistant")
  val expected = ComponentName(this, MemoAssistActivity::class.java)
  val enabled = getSharedPreferences("memo-settings", 0).getBoolean("side-button", false)
  if (intent?.action in setOf(Intent.ACTION_ASSIST, RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE) && enabled && ComponentName.unflattenFromString(selected ?: "") == expected) {
   if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) MemoAlerts.failure(this, "microphone_permission")
   else try { MemoRecordingService.toggle(this) } catch (_: Exception) { MemoAlerts.failure(this, "foreground_unavailable") }
  }
  finish()
 }
}
