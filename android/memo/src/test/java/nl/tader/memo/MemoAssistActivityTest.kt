package nl.tader.memo

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.speech.RecognizerIntent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MemoAssistActivityTest {
 @Test fun handsFreeVoiceSearchRequiresOptInAndSelectedAssistant() {
  val context = RuntimeEnvironment.getApplication()
  shadowOf(context).denyPermissions(Manifest.permission.RECORD_AUDIO)
  val settings = context.getSharedPreferences("memo-settings", 0)
  val chosen = ComponentName(context, MemoAssistActivity::class.java).flattenToString()
  try {
   Settings.Secure.putString(context.contentResolver, "assistant", chosen)
   settings.edit().putBoolean("side-button", true).commit()
   MemoStatus.publish(MemoStatus.State())
   Robolectric.buildActivity(MemoAssistActivity::class.java, Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)).setup()
   assertEquals("microphone_permission", MemoStatus.state.error)
   MemoStatus.publish(MemoStatus.State())
   settings.edit().putBoolean("side-button", false).commit()
   Robolectric.buildActivity(MemoAssistActivity::class.java, Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)).setup()
   assertEquals(MemoStatus.Phase.IDLE, MemoStatus.state.phase)
   settings.edit().putBoolean("side-button", true).commit()
   Settings.Secure.putString(context.contentResolver, "assistant", "other/package")
   Robolectric.buildActivity(MemoAssistActivity::class.java, Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)).setup()
   assertEquals(MemoStatus.Phase.IDLE, MemoStatus.state.phase)
  } finally {
   settings.edit().clear().commit()
   Settings.Secure.putString(context.contentResolver, "assistant", null)
   MemoStatus.publish(MemoStatus.State())
  }
 }

 @Test fun handsFreeHandlerIsInitiallyDisabledAndSystemProtected() {
  val context = RuntimeEnvironment.getApplication()
  val alias = ComponentName(context, "nl.tader.memo.MemoVoiceSearchActivity")
  val info = context.packageManager.getActivityInfo(alias, PackageManager.MATCH_DISABLED_COMPONENTS)
  assertFalse(info.enabled)
  assertEquals("android.permission.ACCESS_VOICE_INTERACTION_SERVICE", info.permission)
 }
}
