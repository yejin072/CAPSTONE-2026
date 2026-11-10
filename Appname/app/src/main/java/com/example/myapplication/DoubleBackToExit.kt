package com.example.myapplication

import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Enables the common two-press back behavior for top-level tabs. */
fun AppCompatActivity.enableDoubleBackToExit() {
    var lastBackPressedAt = 0L
    val callback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastBackPressedAt < 2_000L) {
                finishAffinity()
            } else {
                lastBackPressedAt = now
                Toast.makeText(
                    this@enableDoubleBackToExit,
                    "한번 더 뒤로 가면 앱이 꺼져요.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    onBackPressedDispatcher.addCallback(this, callback)
}
