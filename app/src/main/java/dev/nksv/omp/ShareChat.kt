package dev.nksv.omp

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

// Keep the chooser and the nested SEND intent well inside the Binder transaction budget.
private const val InlineShareChars = 64 * 1024
private const val ExportFolder = "chat-exports"

internal fun List<Line>.writeTranscript(out: Appendable, single: Boolean = false) {
 forEachIndexed { index, line ->
  if (index > 0) out.append("\n\n")
  if (!single) out.append(if (line.who=="user") bi("Вы\n","You\n") else "OMP\n")
  out.append(line.body)
 }
}

internal fun clearOldExports(ctx: Context) {
 val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
 File(ctx.cacheDir, ExportFolder).listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
}

internal fun shareIntent(ctx: Context, lines: List<Line>, single: Boolean): Intent {
 val send = Intent(Intent.ACTION_SEND).setType("text/plain")
 if (lines.sumOf { it.body.length.toLong() + 6 } <= InlineShareChars) {
  return send.putExtra(Intent.EXTRA_TEXT, buildString { lines.writeTranscript(this, single) })
 }
 clearOldExports(ctx)
 val folder = File(ctx.cacheDir, ExportFolder)
 check(folder.isDirectory || folder.mkdirs())
 val file = File.createTempFile("OMP-", ".txt", folder)
 try {
  file.bufferedWriter().use { lines.writeTranscript(it, single) }
  val uri = FileProvider.getUriForFile(ctx, ctx.packageName+".exports", file)
  send.clipData = ClipData.newRawUri(file.name, uri)
  return send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
 } catch (e: Exception) {
  file.delete()
  throw e
 }
}

internal fun Pocket.shareChat(context: Context, lines: List<Line>, single: Boolean = false) {
 scope.launch {
  try {
   val send = withContext(Dispatchers.IO) { shareIntent(context, lines, single) }
   context.startActivity(Intent.createChooser(send, null))
  } catch (e: CancellationException) {
   throw e
  } catch (_: Exception) {
   toast(context.getString(R.string.share_error))
  }
 }
}
