package com.swapnil.smart.aaos.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat

object AppIcons {

    private fun carIcon(size: Int, draw: (Canvas, Paint) -> Unit): CarIcon {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = size / 9f
            strokeCap = Paint.Cap.ROUND
        }
        draw(canvas, paint)
        return CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build()
    }

    fun drive(): CarIcon = carIcon(96) { c, p ->
        c.drawCircle(48f, 48f, 34f, p)
        c.drawLine(48f, 14f, 48f, 36f, p)
        c.drawLine(48f, 82f, 48f, 60f, p)
        c.drawLine(14f, 48f, 36f, 48f, p)
        c.drawLine(82f, 48f, 60f, 48f, p)
    }

    fun music(): CarIcon = carIcon(96) { c, p ->
        c.drawCircle(36f, 66f, 16f, p)
        c.drawCircle(66f, 58f, 16f, p)
        c.drawLine(52f, 66f, 52f, 26f, p)
        c.drawLine(52f, 26f, 78f, 20f, p)
        c.drawLine(78f, 20f, 78f, 58f, p)
    }

    fun go(): CarIcon = carIcon(96) { c, p ->
        val path = android.graphics.Path().apply {
            moveTo(48f, 82f)
            lineTo(28f, 44f)
            cubicTo(28f, 30f, 37f, 20f, 48f, 20f)
            cubicTo(59f, 20f, 68f, 30f, 68f, 44f)
            close()
        }
        p.style = Paint.Style.STROKE
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        c.drawCircle(48f, 44f, 9f, p)
    }

    fun info(): CarIcon = carIcon(96) { c, p ->
        p.style = Paint.Style.FILL
        c.drawCircle(48f, 28f, 9f, p)
        p.style = Paint.Style.STROKE
        c.drawLine(48f, 48f, 48f, 78f, p)
    }

    // ── Climate tiles ──────────────────────────────────────────────────────

    fun minus(): CarIcon = carIcon(96) { c, p ->
        c.drawLine(22f, 48f, 74f, 48f, p)
    }

    fun plus(): CarIcon = carIcon(96) { c, p ->
        c.drawLine(22f, 48f, 74f, 48f, p)
        c.drawLine(48f, 22f, 48f, 74f, p)
    }

    /** Three-blade fan with a small minus or plus badge in the corner. */
    fun fan(up: Boolean): CarIcon = carIcon(96) { c, p ->
        for (angle in listOf(0f, 120f, 240f)) {
            c.save()
            c.rotate(angle, 40f, 52f)
            c.drawOval(32f, 20f, 48f, 48f, p)
            c.restore()
        }
        p.strokeWidth = 7f
        c.drawLine(68f, 18f, 88f, 18f, p)
        if (up) c.drawLine(78f, 8f, 78f, 28f, p)
    }

    fun snowflake(): CarIcon = carIcon(96) { c, p ->
        for (angle in listOf(0f, 60f, 120f)) {
            c.save()
            c.rotate(angle, 48f, 48f)
            c.drawLine(48f, 14f, 48f, 82f, p)
            c.drawLine(48f, 26f, 38f, 18f, p)
            c.drawLine(48f, 26f, 58f, 18f, p)
            c.drawLine(48f, 70f, 38f, 78f, p)
            c.drawLine(48f, 70f, 58f, 78f, p)
            c.restore()
        }
    }

    fun power(): CarIcon = carIcon(96) { c, p ->
        c.drawArc(20f, 22f, 76f, 78f, -60f, 300f, false, p)
        c.drawLine(48f, 14f, 48f, 46f, p)
    }

    /** Speaker; with [muted] a cross instead of sound waves. */
    fun speaker(muted: Boolean): CarIcon = carIcon(96) { c, p ->
        val body = android.graphics.Path().apply {
            moveTo(16f, 38f); lineTo(30f, 38f); lineTo(48f, 22f)
            lineTo(48f, 74f); lineTo(30f, 58f); lineTo(16f, 58f); close()
        }
        p.strokeJoin = Paint.Join.ROUND
        c.drawPath(body, p)
        if (muted) {
            c.drawLine(60f, 36f, 84f, 60f, p)
            c.drawLine(84f, 36f, 60f, 60f, p)
        } else {
            c.drawArc(46f, 34f, 70f, 62f, -50f, 100f, false, p)
            c.drawArc(46f, 20f, 86f, 76f, -50f, 100f, false, p)
        }
    }

    /** Same drawing, tinted: an "on" state the driver can see at a glance. */
    fun tinted(icon: CarIcon, color: androidx.car.app.model.CarColor): CarIcon =
        CarIcon.Builder(icon.icon!!).setTint(color).build()
}