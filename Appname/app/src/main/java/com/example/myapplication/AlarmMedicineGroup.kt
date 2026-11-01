package com.example.myapplication

data class AlarmMedicineGroup(
    val name: String,
    val frequency: Int,
    val times: MutableList<String>  // 예: ["08:00", "13:00", "19:00"]
)