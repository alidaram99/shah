package io.miro.shah.feature.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.view.View
import androidx.core.content.ContextCompat
import io.miro.shah.R
import io.miro.shah.core.designsystem.board.PieceSet
import io.miro.shah.core.designsystem.formatted
import io.miro.shah.core.designsystem.ltrIsolate

internal fun MomentFrame.verdict(context: Context): String {
    val label = context.getString(verdictRes)
    return san?.let { context.getString(R.string.share_move_verdict, ltrIsolate(it), label) } ?: label
}

internal object MomentImage {
    fun board(context: Context, frame: MomentFrame, size: Int): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            drawBoard(context, Canvas(it), frame, size / 8)
        }

    private fun drawBoard(context: Context, canvas: Canvas, frame: MomentFrame, cell: Int) {
        val paint = Paint()
        val pieces = PieceSet.AllPieces.associateWith {
            ContextCompat.getDrawable(context, PieceSet.Default.drawable(it))
        }
        frame.squares().forEachIndexed { index, square ->
            val x = index % 8 * cell
            val y = index / 8 * cell
            paint.color = when {
                square.highlighted && square.light -> 0xffeddb8b.toInt()
                square.highlighted -> 0xffbd9e48.toInt()
                square.light -> 0xffe8ddc6.toInt()
                else -> 0xff78918f.toInt()
            }
            canvas.drawRect(x.toFloat(), y.toFloat(), (x + cell).toFloat(), (y + cell).toFloat(), paint)
            val inset = cell / 12
            pieces[square.piece]?.let { piece ->
                piece.setBounds(x + inset, y + inset, x + cell - inset, y + cell - inset)
                piece.draw(canvas)
            }
        }
    }

    fun card(context: Context, frame: MomentFrame): Bitmap {
        val bitmap = Bitmap.createBitmap(864, 992, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xff172424.toInt())
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        fun text(value: String, y: Float, size: Float, color: Int) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = size
                typeface = Typeface.DEFAULT_BOLD
            }
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, 768)
                .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .build()
            canvas.save()
            canvas.translate(48f, y)
            layout.draw(canvas)
            canvas.restore()
        }

        text(context.getString(R.string.app_name), 30f, 42f, 0xfff7f5ef.toInt())
        canvas.save()
        canvas.translate(48f, 104f)
        drawBoard(context, canvas, frame, 96)
        canvas.restore()

        val verdict = frame.verdict(context)
        val badge = frame.evaluation?.let {
            context.getString(R.string.share_verdict_eval, verdict, it.formatted())
        } ?: verdict
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff304343.toInt() }
        canvas.drawRoundRect(48f, 898f, 816f, 958f, 16f, 16f, paint)
        canvas.save()
        canvas.translate(if (rtl) -14f else 14f, 0f)
        text(badge, 913f, 30f, 0xfff7f5ef.toInt())
        canvas.restore()
        return bitmap
    }
}
