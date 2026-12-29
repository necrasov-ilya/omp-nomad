package dev.nksv.omp

import android.content.Context
import android.content.Intent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ShareChatTest {
 @Test fun smallMessagesShareTextAndLongThreadsKeepTheirLastLine() {
  val ctx: Context = RuntimeEnvironment.getApplication()
  val line = Line("agent", "Ответ")
  val single = shareIntent(ctx, listOf(line), true)
  check(single.getStringExtra(Intent.EXTRA_TEXT) == line.body)
  check(single.clipData == null)
  val text = "АБВ".repeat(50000)
  val thread = shareIntent(ctx, listOf(Line("user", text), line), false)
  check(!thread.hasExtra(Intent.EXTRA_TEXT))
  check(thread.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
  val uri = requireNotNull(thread.clipData).getItemAt(0).uri
  check(uri.authority == ctx.packageName+".exports")
  val saved = requireNotNull(ctx.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
  check(saved == "Вы\n$text\n\nOMP\nОтвет")
  val folder = File(ctx.cacheDir,"chat-exports")
  val previous = File(folder, "old.txt").apply { writeText("old"); setLastModified(1) }
  clearOldExports(ctx)
  check(!previous.exists() && folder.listFiles()!!.size == 1)
 }
}
