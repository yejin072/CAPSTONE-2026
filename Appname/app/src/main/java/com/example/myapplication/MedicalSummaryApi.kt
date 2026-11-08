package com.example.myapplication

import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface MedicalSummaryApi {

    // 상담 녹음 STT
    @Multipart
    @POST("stt")
    suspend fun sendAudio(
        @Part file: MultipartBody.Part
    ): Response<ResponseBody>

    // 약봉투 OCR
    @Multipart
    @POST("medicine-ocr")
    suspend fun sendMedicineImage(
        @Part file: MultipartBody.Part
    ): Response<ResponseBody>
}