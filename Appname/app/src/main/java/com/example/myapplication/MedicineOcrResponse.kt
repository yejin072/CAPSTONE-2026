package com.example.myapplication

import com.google.gson.annotations.SerializedName

data class MedicineOcrResponse(
    @SerializedName("medicines")
    val medicines: List<Medicine>? = emptyList()
)
