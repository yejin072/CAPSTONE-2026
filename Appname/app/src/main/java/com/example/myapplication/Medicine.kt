package com.example.myapplication

import com.google.gson.annotations.SerializedName

data class Medicine(
    @SerializedName("약품코드")
    val code: String = "",

    @SerializedName("약품명")
    val name: String = "",

    @SerializedName("복용량")
    val dosage: String = "",

    @SerializedName("횟수")
    val frequency: Int = 0,

    @SerializedName("일수")
    val days: Int = 0,

    @SerializedName("점수")
    val score: Double = 0.0,

    @SerializedName("복용시간")
    val doseTimes: List<String> = emptyList(),

    @SerializedName("복용시작일")
    val startDate: String = "",

    @SerializedName("복용종료일")
    val endDate: String = ""
)
