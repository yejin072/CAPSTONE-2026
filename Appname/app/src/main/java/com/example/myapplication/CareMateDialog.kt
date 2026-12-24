package com.example.myapplication

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

object CareMateDialog {

    private const val BLUE = "#3452B5"
    private const val IVORY = "#F5F1E8"
    private const val DARK = "#263238"
    private const val GRAY = "#777777"

    fun show(
        context: Context,
        title: String,
        message: String,
        positiveText: String,
        negativeText: String? = null,
        iconText: String = "✦",
        cancelable: Boolean = true,
        onPositive: () -> Unit,
        onNegative: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null
    ) {
        val dialog = Dialog(context)
        val density = context.resources.displayMetrics.density

        fun dp(value: Int): Int =
            (value * density).toInt()

        fun background(
            color: String,
            radius: Int
        ) = GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = dp(radius).toFloat()
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(26), dp(24), dp(22))
            setBackground(background(IVORY, 24))
        }

        val icon = TextView(context).apply {
            text = iconText
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = background(BLUE, 50)
            layoutParams = LinearLayout.LayoutParams(
                dp(58),
                dp(58)
            )
        }

        val titleView = TextView(context).apply {
            text = title
            textSize = 21f
            setTextColor(Color.parseColor(BLUE))
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(10))
        }

        val messageView = TextView(context).apply {
            text = message
            textSize = 16f
            setTextColor(Color.parseColor(DARK))
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(0, 0, 0, dp(22))
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        fun makeButton(
            text: String,
            color: String,
            textColor: String,
            action: () -> Unit
        ): TextView {
            return TextView(context).apply {
                this.text = text
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(textColor))
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = background(color, 14)
                setPadding(dp(10), dp(14), dp(10), dp(14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
        }

        if (negativeText != null) {
            val negativeButton = makeButton(
                negativeText,
                "#FFFFFF",
                BLUE
            ) {
                onNegative?.invoke()
            }

            buttonRow.addView(
                negativeButton,
                LinearLayout.LayoutParams(
                    0,
                    dp(52),
                    1f
                ).apply {
                    marginEnd = dp(8)
                }
            )
        }

        val positiveButton = makeButton(
            positiveText,
            BLUE,
            "#FFFFFF",
            onPositive
        )

        buttonRow.addView(
            positiveButton,
            LinearLayout.LayoutParams(
                0,
                dp(52),
                1f
            )
        )

        root.addView(icon)
        root.addView(titleView)
        root.addView(messageView)
        root.addView(
            buttonRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        dialog.setContentView(root)
        dialog.setCancelable(cancelable)
        dialog.setOnCancelListener {
            onCancel?.invoke()
        }

        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)

            val screenWidth =
                context.resources.displayMetrics.widthPixels

            setLayout(
                minOf(screenWidth - dp(40), dp(420)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        dialog.show()

        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)

            val screenWidth =
                context.resources.displayMetrics.widthPixels

            setLayout(
                minOf(screenWidth - dp(40), dp(420)),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }
}
