
package com.example.myapplication

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GuardianHomeActivity : Activity() {

    // 테스트할 복약 상태
    // BEFORE[보호자 연결 후(복용 시간 전), PROGRESS(복용자가 복용을 진행중일때), MISSED(복용자가 미복용했을때), COMPLETED(복용자가 모두 복용 완료했을때) 중 하나 선택
    private val currentStatus = Status.COMPLETED //<-여기에 복약 상태 넣으면 각 복약상태 화면 나옴

    enum class Status {
        BEFORE, PROGRESS, MISSED, COMPLETED
    }

    data class Medicine(
        val name: String,
        val time: String,
        val status: String
    )

    private val medicines = listOf(
        Medicine("글로르페나민", "오전 8:00", "예정"),
        Medicine("아세트아미노펜", "오후 1:00", "예정"),
        Medicine("혈압약", "오후 7:00", "예정")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 상태 표시줄 설정
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
        )
        window.statusBarColor = Color.rgb(243, 241, 234)
        window.navigationBarColor = Color.rgb(243, 241, 234)

        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        setContentView(R.layout.activity_guardian_home)

        // 오늘 날짜 자동 표시
        val dateText = findViewById<TextView>(R.id.dateText)

        dateText.text = SimpleDateFormat(
            "M월 d일 EEEE",
            Locale.KOREA
        ).format(Date())

        // 누구누구 보호자
        findViewById<TextView>(R.id.userName).text =
            "김건강님 보호자"

        // 복약 상태에 따른 화면 표시
        showStatus(currentStatus)
    }

    private fun showStatus(status: Status) {

        val before = findViewById<View>(R.id.beforeCard)
        val progress = findViewById<View>(R.id.progressCard)
        val missed = findViewById<View>(R.id.missedCard)
        val completed = findViewById<View>(R.id.completedCard)
        val emergency = findViewById<View>(R.id.emergencyText)

        // 모든 상태 화면 숨기기
        before.visibility = View.GONE
        progress.visibility = View.GONE
        missed.visibility = View.GONE
        completed.visibility = View.GONE
        emergency.visibility = View.GONE

        val updatedList = when (status) {

            // ① 복용 전
            Status.BEFORE -> {
                before.visibility = View.VISIBLE

                medicines.map {
                    it.copy(status = "예정")
                }
            }

            // ② 복용 진행 중
            Status.PROGRESS -> {
                progress.visibility = View.VISIBLE

                findViewById<TextView>(R.id.progressText).text =
                    "2 / 3 완료"

                findViewById<ProgressBar>(R.id.progressBar).progress =
                    66

                findViewById<TextView>(R.id.lastTimeText).text =
                    "마지막 복용 오후 1:00"

                medicines.mapIndexed { index, medicine ->
                    medicine.copy(
                        status = if (index < 2) "완료" else "예정"
                    )
                }
            }

            // ③ 복용 누락
            Status.MISSED -> {
                missed.visibility = View.VISIBLE
                emergency.visibility = View.VISIBLE

                findViewById<TextView>(R.id.missedMedicineText).text =
                    "혈압약"

                findViewById<TextView>(R.id.missedTimeText).text =
                    "오후 7:00 · 30분 지남"

                medicines.mapIndexed { index, medicine ->
                    medicine.copy(
                        status = if (index < 2) "완료" else "미복용"
                    )
                }
            }

            // ④ 전체 복용 완료
            Status.COMPLETED -> {
                completed.visibility = View.VISIBLE

                findViewById<TextView>(R.id.completedTimeText).text =
                    "마지막 복용 시간 오후 8:00"

                medicines.map {
                    it.copy(status = "완료")
                }
            }
        }

        showMedicineList(updatedList)
    }

    private fun showMedicineList(list: List<Medicine>) {

        val container = findViewById<LinearLayout>(R.id.medicineList)
        container.removeAllViews()

        list.forEach { medicine ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(12), dp(10))
                background = roundedBackground(Color.WHITE, 18f)
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            val name = TextView(this).apply {
                text = medicine.name
                textSize = 16f
                setTextColor(Color.rgb(52, 82, 181))
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val time = TextView(this).apply {
                text = medicine.time
                textSize = 12f
                setTextColor(Color.rgb(96, 125, 139))
            }

            info.addView(name)
            info.addView(time)

            val statusColor = when (medicine.status) {
                "완료" -> Color.rgb(94, 195, 125)
                "미복용" -> Color.rgb(255, 160, 160)
                else -> Color.rgb(165, 210, 255)
            }

            val statusText = TextView(this).apply {
                text = medicine.status
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(5), dp(14), dp(5))
                background = roundedBackground(statusColor, 20f)
            }

            row.addView(
                info,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )

            row.addView(statusText)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.bottomMargin = dp(10)

            container.addView(row, params)
        }
    }

    private fun roundedBackground(
        color: Int,
        radius: Float
    ): GradientDrawable {

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}

