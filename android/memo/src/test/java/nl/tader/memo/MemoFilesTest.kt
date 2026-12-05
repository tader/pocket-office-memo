package nl.tader.memo

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MemoFilesTest {
 @Test fun finalizedAndInterruptedRecordingsRemainDistinct() {
  val context = RuntimeEnvironment.getApplication(); val dir = MemoFiles.directory(context); dir.deleteRecursively()
  try {
   val first = MemoFiles.newPartial(context); val second = MemoFiles.newPartial(context)
   assertNotEquals(first.name, second.name); first.writeText("one"); second.writeText("interrupted")
   val saved = MemoFiles.finish(first)
   assertTrue(saved.name.endsWith(".m4a")); assertEquals("one", saved.readText()); assertFalse(first.exists())
   assertEquals(setOf(saved.name, second.name), MemoFiles.recordings(context).map { it.name }.toSet())
   assertEquals("interrupted", second.readText())
  } finally { dir.deleteRecursively() }
 }
}
