package com.example.myapplication

data class ConsultationHistory(
    val documentId: String = "",
    val date: String = "",
    val title: String = "",
    val summary: String = "", // 👈 실제 요약 내용 필드 추가
    val tag: String = ""
)