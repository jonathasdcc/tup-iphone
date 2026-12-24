package com.noop.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.PathParser

/**
 * An award's badge as shapes instead of a picture, so it is sharp at whatever size it is shown. One command a
 * line, on a square of 120 by 120, written by exportar.py from the approved drawing:
 *
 * `T sx sy dx dy` opens a group, `K path` opens one cut to a shape, `Z` closes either; `H inner outer` is the glow
 * behind the diamonds; `F colour path` fills; `S` and `E colour width path` draw a line with round or plain ends;
 * `C colour x y r` is a disc, `O colour width x y r` a ring and `R colour x y w h r` a rounded box.
 */
internal object BadgeDrawing {
    private const val SIDE = 120f

    /** The size is the one on screen, in pixels: the shapes are drawn for exactly those. */
    fun bitmap(text: String, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
        val canvas = Canvas(b)
        canvas.scale(px / SIDE, px / SIDE)
        draw(text, canvas)
    }

    fun draw(text: String, canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        text.lineSequence().filter { it.isNotEmpty() }.forEach { line(it, canvas, paint) }
    }

    private fun line(line: String, canvas: Canvas, paint: Paint) {
        when (val kind = line[0]) {
            'Z' -> canvas.restore()
            'T' -> numbers(line, 1).let { (sx, sy, dx, dy) -> canvas.save(); canvas.translate(dx, dy); canvas.scale(sx, sy) }
            'K' -> { canvas.save(); canvas.clipPath(path(line.substring(2))) }
            'H' -> {
                val (inner, outer) = line.substring(2).split(' ').map(::colour)
                val middle = SIDE / 2
                fill(paint, inner)
                paint.color = -0x1000000
                paint.shader = RadialGradient(middle, middle, middle, intArrayOf(inner, inner, outer), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                canvas.drawCircle(middle, middle, middle, paint)
                paint.shader = null
            }
            'F' -> { val (c, d) = line.substring(2).split(' ', limit = 2); fill(paint, colour(c)); canvas.drawPath(path(d), paint) }
            'S', 'E' -> {
                val (c, w, d) = line.substring(2).split(' ', limit = 3)
                stroke(paint, colour(c), w.toFloat(), round = kind == 'S')
                canvas.drawPath(path(d), paint)
            }
            'C' -> numbers(line, 2).let { (x, y, r) -> fill(paint, colourOf(line)); canvas.drawCircle(x, y, r, paint) }
            'O' -> numbers(line, 2).let { (w, x, y, r) -> stroke(paint, colourOf(line), w, round = false); canvas.drawCircle(x, y, r, paint) }
            'R' -> numbers(line, 2).let { (x, y, w, h, r) -> fill(paint, colourOf(line)); canvas.drawRoundRect(x, y, x + w, y + h, r, r, paint) }
            else -> throw IllegalArgumentException(line)
        }
    }

    private fun numbers(line: String, from: Int) = line.split(' ').drop(from).map { it.toFloat() }
    private fun colourOf(line: String) = colour(line.substring(2, line.indexOf(' ', 2)))
    private fun colour(hex: String): Int = (if (hex.length == 6) "ff$hex" else hex).toLong(16).toInt()
    private fun path(d: String): Path = PathParser.createPathFromPathData(d)

    private fun fill(p: Paint, colour: Int) {
        p.style = Paint.Style.FILL
        p.color = colour
    }

    private fun stroke(p: Paint, colour: Int, width: Float, round: Boolean) {
        p.style = Paint.Style.STROKE
        p.color = colour
        p.strokeWidth = width
        p.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        p.strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
    }
}
