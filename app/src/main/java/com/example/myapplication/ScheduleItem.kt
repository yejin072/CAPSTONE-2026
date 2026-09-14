package com.example.myapplication

data class ScheduleItem(
    val year: Int,
    val month: Int,      // 1~12
    val day: Int,
    val title: String,
    val time: String,
    val type: String     // "hospital"(내원, 파란점) or "medicine"(복약, 초록점)
)