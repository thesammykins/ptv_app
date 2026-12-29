package com.sammykins.ptv.widget

import android.content.Context
import android.util.SizeF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fitted

/** What leaves close by. */
class NearEasel(
    context: Context,
    sharpness: Float,
) : Easel(context, sharpness) {
    /** What leaves close by, in a widget of this [size] in dp, or [words] in place of it. */
    fun draw(
        size: SizeF,
        news: NearNews?,
        now: Long,
        words: String?,
        button: Button?,
    ): Drawn<Shown> {
        val unit = unit(size, PAD * 2 + ROW)
        var rows = emptyList<Shown>()
        var top = 0f
        var headed = false
        val picture =
            draw(size, unit) {
                val whole = this.size
                val narrow = whole.width < NARROW.toPx()
                headed = whole.height >= (PAD * 2 + HEAD + ROW).toPx()
                val body = Rect(PAD.toPx(), (if (headed) PAD + HEAD else PAD).toPx(), whole.width - PAD.toPx(), whole.height - PAD.toPx())
                top = body.top
                if (headed) head(news?.near?.suburb.orEmpty(), button)
                val layout = if (narrow) Layout.Below else if (headed && unit.density / screen.density > LARGE) Layout.Between else Layout.Beside
                val least = if (layout == Layout.Between) ROW + TOWARD else ROW
                val most = if (headed) ((body.height + SEAM.toPx()) / (least + SEAM).toPx()).toInt().coerceAtLeast(1) else 1
                rows = if (words == null) news?.near?.lines.orEmpty().closest(most, now) else emptyList()
                val say = words ?: "Nothing leaves here soon".takeIf { news?.near?.lines?.isEmpty() == true }
                if (say != null) say(say, body)
                if (!headed && narrow) {
                    rows.firstOrNull()?.let { small(it, now, body) }
                } else {
                    val tall = (body.height - SEAM.toPx() * (rows.size - 1)) / rows.size
                    rows.forEachIndexed { i, shown ->
                        val row = Rect(Offset(body.left, body.top + (tall + SEAM.toPx()) * i), Size(body.width, tall))
                        card(row, first = i == 0, last = i == rows.lastIndex)
                        row(shown, now, row, layout)
                    }
                }
            }
        return Drawn(picture, rows, real(top), unit.real(PAD), updates = headed && button != null)
    }

    private fun DrawScope.head(
        name: String,
        button: Button?,
    ) {
        val middle = corner
        val text = ruler.fitted(name, Type.small.copy(fontWeight = FontWeight.Medium), upTo(middle.x - (PAD + 32.dp).toPx()))
        drawText(text, quiet, Offset((PAD + 10.dp).toPx(), middle.y - text.size.height / 2f))
        update(button, middle)
    }

    private companion object {
        /** Text this large leaves no room for where a line goes beside its sign. */
        const val LARGE = 1.1f

        /** The least that a row can be. */
        val ROW = 62.dp
    }
}
