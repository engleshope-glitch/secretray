package com.calendarmanager.calendar.lockscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import com.calendarmanager.calendar.core.LAlign
import com.calendarmanager.calendar.core.LBackground
import com.calendarmanager.calendar.core.LCircle
import com.calendarmanager.calendar.core.LLine
import com.calendarmanager.calendar.core.LOp
import com.calendarmanager.calendar.core.LRoundRect
import com.calendarmanager.calendar.core.LRoundRectStroke
import com.calendarmanager.calendar.core.LScene
import com.calendarmanager.calendar.core.LText
import com.calendarmanager.calendar.core.LockscreenInput
import com.calendarmanager.calendar.core.LockscreenScene
import kotlin.math.max

/**
 * 잠금화면 배경 렌더러(v1.2.20) — 순수 Kotlin 이 만든 장면([LockscreenScene])을 안드로이드 Canvas 에 그린다.
 *
 * 배경(다크 그라데이션 또는 사진+어둡게 덮기) → 카드·글자 순서로 그린다.
 * 사진은 고른 content:// 주소에서 화면을 꽉 채우게 잘라(cover) 그려 미리보기와 실제 배경이 같은 장면이 된다.
 */
object LockscreenRenderer {

    fun render(context: Context, input: LockscreenInput): Bitmap {
        val scene = LockscreenScene.build(input)
        val bitmap = Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(context, canvas, scene, input.settings.photoUri)
        drawOps(canvas, scene.ops)
        return bitmap
    }

    private fun drawBackground(context: Context, canvas: Canvas, scene: LScene, photoUri: String) {
        val w = scene.width.toFloat()
        val h = scene.height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val g = LockscreenScene.darkGradient()
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(g.top, g.mid, g.bottom),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val bg = scene.background as? LBackground.Photo ?: return
        val photo = loadPhoto(context, photoUri, scene.width, scene.height) ?: return
        val scale = max(w / photo.width, h / photo.height)
        val dw = photo.width * scale
        val dh = photo.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawBitmap(photo, null, RectF(left, top, left + dw, top + dh), paint)
        // 사진 위에 어둡게 덮어 카드·글자가 늘 읽히게 한다.
        paint.color = ((bg.dim * 255f).toInt().coerceIn(0, 255) shl 24)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0x59000000.toInt(), 0x00000000.toInt(), 0x99000000.toInt()),
            floatArrayOf(0f, 0.4f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        photo.recycle()
    }

    private fun drawOps(canvas: Canvas, ops: List<LOp>) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val typeRegular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val typeBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        for (op in ops) {
            when (op) {
                is LRoundRect -> {
                    fill.color = op.color
                    canvas.drawRoundRect(op.x, op.y, op.x + op.w, op.y + op.h, op.r, op.r, fill)
                }

                is LRoundRectStroke -> {
                    stroke.color = op.color
                    stroke.strokeWidth = op.stroke
                    canvas.drawRoundRect(op.x, op.y, op.x + op.w, op.y + op.h, op.r, op.r, stroke)
                }

                is LCircle -> {
                    op.fill?.let {
                        fill.color = it
                        canvas.drawCircle(op.cx, op.cy, op.r, fill)
                    }
                    op.stroke?.let {
                        stroke.color = it
                        stroke.strokeWidth = op.strokeWidth
                        canvas.drawCircle(op.cx, op.cy, op.r, stroke)
                    }
                }

                is LLine -> {
                    stroke.color = op.color
                    stroke.strokeWidth = op.width
                    canvas.drawLine(op.x1, op.y1, op.x2, op.y2, stroke)
                }

                is LText -> {
                    fill.color = op.color
                    fill.textSize = op.size
                    fill.typeface = if (op.bold) typeBold else typeRegular
                    fill.textAlign = when (op.align) {
                        LAlign.LEFT -> Paint.Align.LEFT
                        LAlign.CENTER -> Paint.Align.CENTER
                        LAlign.RIGHT -> Paint.Align.RIGHT
                    }
                    fill.isStrikeThruText = op.strike
                    canvas.drawText(op.text, op.x, op.baseline, fill)
                }
            }
        }
    }

    /** 고른 사진을 화면 크기에 맞춰 줄여 읽는다(없거나 못 읽으면 null → 기본 다크로 그려진다). */
    private fun loadPhoto(context: Context, uriText: String, w: Int, h: Int): Bitmap? {
        if (uriText.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(uriText)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }
}
