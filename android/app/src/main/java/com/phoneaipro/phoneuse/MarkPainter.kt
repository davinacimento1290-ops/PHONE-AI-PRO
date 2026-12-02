package com.phoneaipro.phoneuse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/**
 * Adapted from OpenPhoneUse MarkPainter.kt.
 * Copyright (c) 2026 joungminsung. See third_party/openphoneuse/LICENSE.
 * Paints numbered accessibility targets onto a mutable screenshot.
 */
object MarkPainter {
    private val COLORS = intArrayOf(
        Color.rgb(230, 25, 75), Color.rgb(0, 130, 200), Color.rgb(60, 160, 60), Color.rgb(245, 130, 48),
        Color.rgb(145, 30, 180), Color.rgb(0, 128, 128), Color.rgb(170, 110, 40), Color.rgb(128, 0, 0),
    )

    fun paint(bitmap: Bitmap, marks: List<ScreenMark>, scale: Float) {
        if (!bitmap.isMutable) return
        val canvas = Canvas(bitmap)
        val textSize = MarkLayout.textSize(bitmap.width, bitmap.height)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            isFakeBoldText = true
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, textSize / 9)
        }
        val fill = Paint().apply { style = Paint.Style.FILL }
        val tags = MarkLayout.place(marks, scale, bitmap.width, bitmap.height) { text.measureText(it) }
        for (tag in tags) {
            outline.color = COLORS[tag.index % COLORS.size]
            canvas.drawRect(RectF(tag.box.left, tag.box.top, tag.box.right, tag.box.bottom), outline)
        }
        for (tag in tags) {
            fill.color = COLORS[tag.index % COLORS.size]
            canvas.drawRect(RectF(tag.tag.left, tag.tag.top, tag.tag.right, tag.tag.bottom), fill)
            canvas.drawText(tag.label, tag.tag.left + tag.pad, tag.tag.bottom - tag.pad - text.descent() / 2, text)
        }
    }
}
