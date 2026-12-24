package com.example.myapplication

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class DonutView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var percentage: Float = 0f

    private val bgPaint = Paint().apply {
        color = Color.parseColor("#EAE5DC")
        style = Paint.Style.STROKE
        strokeWidth = 36f
        isAntiAlias = true
    }

    private val fgPaint = Paint().apply {
        color = Color.parseColor("#2B3E88")
        style = Paint.Style.STROKE
        strokeWidth = 36f
        strokeCap = Paint.Cap.ROUND
        isAntiAlias = true
    }

    private val rectF = RectF()

    fun setPercentage(percent: Float) {
        this.percentage = percent
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val width = width.toFloat()
        val height = height.toFloat()
        val radius = Math.min(width, height) / 2f - 20f // 🎯 문법 오류 및 잘림 현상 해결

        rectF.set(
            width / 2f - radius,
            height / 2f - radius,
            width / 2f + radius,
            height / 2f + radius
        )

        // 1. 전체 배경 트랙 그리기
        canvas.drawArc(rectF, 0f, 360f, false, bgPaint)

        // 2. 🎯 실시간 퍼센트 변수 값에 따른 각도 연산 반영
        val sweepAngle = 360f * (percentage / 100f)
        canvas.drawArc(rectF, -90f, sweepAngle, false, fgPaint)
    }
}