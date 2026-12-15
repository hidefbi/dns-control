/*
 * Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.ui.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import com.celzero.bravedns.R
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

class ReliefCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle
) : MaterialCardView(context, attrs, defStyleAttr) {

    private val edge = resources.displayMetrics.density * 3f
    private val strokeEdge = resources.displayMetrics.density * 1.5f
    private val lightColor = MaterialColors.getColor(context, R.attr.reliefLight, Color.TRANSPARENT)
    private val darkColor = MaterialColors.getColor(context, R.attr.reliefDark, Color.TRANSPARENT)
    private val strokeColor = MaterialColors.getColor(context, R.attr.cardEdgeColor, Color.TRANSPARENT)
    private val lightPaint = edgePaint(edge)
    private val darkPaint = edgePaint(edge)
    private val strokePaint = edgePaint(strokeEdge).apply { color = strokeColor }
    private val edgeRect = RectF()
    private val strokeRect = RectF()

    private fun edgePaint(width: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val fw = w.toFloat()
        val fh = h.toFloat()
        val stops = floatArrayOf(0f, 0.5f, 1f)
        lightPaint.shader = LinearGradient(
            0f, 0f, fw, fh,
            intArrayOf(lightColor, Color.TRANSPARENT, Color.TRANSPARENT),
            stops,
            Shader.TileMode.CLAMP
        )
        darkPaint.shader = LinearGradient(
            fw, fh, 0f, 0f,
            intArrayOf(darkColor, Color.TRANSPARENT, Color.TRANSPARENT),
            stops,
            Shader.TileMode.CLAMP
        )
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val inset = edge / 2f
        val corner = (radius - inset).coerceAtLeast(0f)
        edgeRect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(edgeRect, corner, corner, lightPaint)
        canvas.drawRoundRect(edgeRect, corner, corner, darkPaint)
        if (Color.alpha(strokeColor) == 0) return
        val strokeInset = strokeEdge / 2f
        val strokeCorner = (radius - strokeInset).coerceAtLeast(0f)
        strokeRect.set(strokeInset, strokeInset, width - strokeInset, height - strokeInset)
        canvas.drawRoundRect(strokeRect, strokeCorner, strokeCorner, strokePaint)
    }
}
