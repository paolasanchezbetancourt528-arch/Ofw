package com.bitacora.app.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale

class Preset(
    val id: String,
    val name: String,
    val base: Color,
    val grad: List<Color>? = null,
    val doodle: Color? = null
)

object Presets {
    val all: List<Preset> = listOf(
        Preset("default", "Original", Color(0xFF0B141A)),
        Preset("doodle-dark", "Garabatos", Color(0xFF0B141A), doodle = Color(0x29869AA0)),
        Preset("doodle-green", "Garabatos verde", Color(0xFF0A1C17), doodle = Color(0x3800A884)),
        Preset("doodle-light", "Clásico claro", Color(0xFFE5DDD5), doodle = Color(0x29465046)),
        Preset("midnight", "Medianoche", Color(0xFF0D1B2A)),
        Preset("forest", "Bosque", Color(0xFF10231B)),
        Preset("wine", "Vino", Color(0xFF2A121A)),
        Preset("plum", "Ciruela", Color(0xFF1E1530)),
        Preset("graphite", "Grafito", Color(0xFF1F2123)),
        Preset("sand", "Arena", Color(0xFFD9CCB0)),
        Preset("sky", "Cielo", Color(0xFFCFE0EA)),
        Preset("sunset", "Atardecer", Color(0xFF1A1038), grad = listOf(Color(0xFF1A1038), Color(0xFF3B1D5A), Color(0xFF7A2F4F))),
        Preset("ocean", "Océano", Color(0xFF04202C), grad = listOf(Color(0xFF04202C), Color(0xFF0B4A5C), Color(0xFF128A8A))),
        Preset("aurora", "Aurora", Color(0xFF0B1F1A), grad = listOf(Color(0xFF0B1F1A), Color(0xFF0F4A3A), Color(0xFF2A7A5A))),
        Preset("embers", "Brasas", Color(0xFF1C0F0A), grad = listOf(Color(0xFF1C0F0A), Color(0xFF4A2312), Color(0xFFA0522D)))
    )

    fun find(id: String): Preset = all.firstOrNull { it.id == id } ?: all[0]

    private val brushes = HashMap<String, ShaderBrush>()

    fun doodleBrush(p: Preset): ShaderBrush? {
        val c = p.doodle ?: return null
        val cached = brushes[p.id]
        if (cached != null) return cached
        val b = ShaderBrush(ImageShader(makeDoodle(c.toArgb()), TileMode.Repeated, TileMode.Repeated))
        brushes[p.id] = b
        return b
    }
}

private fun bubblePath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.addRoundRect(RectF(2f, 3f, 22f, 16f), 3f, 3f, android.graphics.Path.Direction.CW)
    p.moveTo(7f, 16f)
    p.lineTo(6f, 21f)
    p.lineTo(12f, 16f)
    return p
}

private fun heartPath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.moveTo(12f, 21f)
    p.cubicTo(5f, 16f, 2f, 12f, 2f, 8.5f)
    p.cubicTo(2f, 5.5f, 4.2f, 4f, 6.5f, 4f)
    p.cubicTo(8.7f, 4f, 10.9f, 5.2f, 12f, 7f)
    p.cubicTo(13.1f, 5.2f, 15.3f, 4f, 17.5f, 4f)
    p.cubicTo(19.8f, 4f, 22f, 5.5f, 22f, 8.5f)
    p.cubicTo(22f, 12f, 19f, 16f, 12f, 21f)
    p.close()
    return p
}

private fun starPath(): android.graphics.Path {
    val p = android.graphics.Path()
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) 10.0 else 4.2
        val a = -Math.PI / 2 + i * Math.PI / 5
        val x = (12 + r * Math.cos(a)).toFloat()
        val y = (12 + r * Math.sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

private fun facePath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.addCircle(12f, 12f, 9f, android.graphics.Path.Direction.CW)
    p.addCircle(9f, 10f, 0.8f, android.graphics.Path.Direction.CW)
    p.addCircle(15f, 10f, 0.8f, android.graphics.Path.Direction.CW)
    p.addArc(RectF(7f, 8f, 17f, 18f), 30f, 120f)
    return p
}

private fun notePath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.moveTo(9f, 18f)
    p.lineTo(9f, 5f)
    p.lineTo(20f, 3f)
    p.lineTo(20f, 16f)
    p.addCircle(6f, 18f, 3f, android.graphics.Path.Direction.CW)
    p.addCircle(17f, 16f, 3f, android.graphics.Path.Direction.CW)
    return p
}

private fun cameraPath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.addRoundRect(RectF(2f, 7f, 22f, 20f), 2f, 2f, android.graphics.Path.Direction.CW)
    p.addCircle(12f, 13.5f, 3.5f, android.graphics.Path.Direction.CW)
    p.moveTo(8f, 7f)
    p.lineTo(9.5f, 4f)
    p.lineTo(14.5f, 4f)
    p.lineTo(16f, 7f)
    return p
}

private fun leafPath(): android.graphics.Path {
    val p = android.graphics.Path()
    p.moveTo(5f, 19f)
    p.cubicTo(5f, 11f, 10f, 5f, 20f, 4f)
    p.cubicTo(20f, 14f, 14f, 19f, 5f, 19f)
    p.close()
    p.moveTo(5f, 19f)
    p.lineTo(13f, 11f)
    return p
}

/** Papel tapiz de garabatos (íconos de contorno) que se repite como mosaico. */
private fun makeDoodle(color: Int): ImageBitmap {
    val size = 320
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.5f
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = color
    fun place(x: Float, y: Float, rot: Float, path: android.graphics.Path) {
        c.save()
        c.translate(x, y)
        c.scale(2f, 2f)
        c.rotate(rot, 12f, 12f)
        c.drawPath(path, paint)
        c.restore()
    }
    place(14f, 16f, -8f, bubblePath())
    place(176f, 10f, 10f, heartPath())
    place(92f, 100f, 6f, starPath())
    place(236f, 104f, -10f, facePath())
    place(10f, 180f, 8f, notePath())
    place(168f, 196f, -6f, cameraPath())
    place(258f, 252f, 12f, leafPath())
    place(88f, 258f, -12f, bubblePath())
    return bmp.asImageBitmap()
}

/** Fondo de un chat: un preset (color, degradado, garabatos) o la foto del usuario. */
@Composable
fun Wallpaper(bgId: String, custom: ImageBitmap?, dim: Int, modifier: Modifier = Modifier) {
    if (bgId == "custom" && custom != null) {
        Box(modifier) {
            Image(bitmap = custom, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim.coerceIn(0, 80) / 100f)))
        }
    } else {
        val p = Presets.find(bgId)
        val sb = Presets.doodleBrush(p)
        val grad = p.grad
        Box(
            modifier.drawBehind {
                if (grad != null) drawRect(brush = Brush.verticalGradient(grad)) else drawRect(color = p.base)
                if (sb != null) drawRect(brush = sb)
            }
        )
    }
}
