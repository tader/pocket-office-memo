package nl.tader.memo

import android.app.NotificationManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MemoAlertsTest {
 @Test fun failureIsReportedWhenWorkspaceIsClosed() {
  val context = RuntimeEnvironment.getApplication()
  MemoAlerts.failure(context, "record_interrupted")
  assertEquals(MemoStatus.Phase.ERROR, MemoStatus.state.phase)
  assertEquals("record_interrupted", MemoStatus.state.error)
  assertNotNull(Shadows.shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(7197))
 }
}
