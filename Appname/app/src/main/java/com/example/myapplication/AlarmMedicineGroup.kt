package com.example.myapplication

data class AlarmMedicineGroup(
    val documentId: String,
    val name: String,
    val frequency: Int,
    val times: MutableList<String>,
    val enabledTimes: MutableSet<String> = times.toMutableSet()
)
