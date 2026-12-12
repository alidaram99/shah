package io.miro.shah.feature.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import io.miro.shah.R
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MomentFileProvider : FileProvider()

private enum class Format(val title: Int) {
    IMAGE(R.string.share_image),
    FULL_PGN(R.string.share_full_pgn),
    MOMENT_PGN(R.string.share_moment_pgn),
    FEN(R.string.share_fen),
}

@Composable
internal fun ShareMomentDialog(moment: ShareMoment, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_moment)) },
        text = {
            Column {
                Format.entries.filter { it != Format.MOMENT_PGN || moment.ply in 1 until moment.game.plyCount }
                    .forEach { format ->
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    val send = withContext(Dispatchers.IO) { shareIntent(context, moment, format) }
                                    context.startActivity(Intent.createChooser(send, context.getText(R.string.share_moment)))
                                    onDismiss()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    Toast.makeText(context, R.string.share_error, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { Text(stringResource(format.title)) }
                    }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.share_close)) }
        },
    )
}

private fun shareIntent(context: Context, moment: ShareMoment, format: Format): Intent =
    Intent(Intent.ACTION_SEND).apply {
        if (format == Format.IMAGE) {
            val dir = File(context.cacheDir, "shared-moments").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File.createTempFile("shah-moment-", ".png", dir)
            try {
                val bitmap = MomentImage.card(context, moment.frame)
                try {
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally {
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".moments", file)
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            type = "text/plain"
            val text = if (format == Format.FEN) moment.frame.fen else moment.pgn(format == Format.MOMENT_PGN)
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }
