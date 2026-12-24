package com.example.myapplication

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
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

    // DUR 조회: Firebase 로그인 사용자의 ID 토큰을 명시적으로 전달
    @POST("dur-check")
    suspend fun checkDur(
        @Header("Authorization") authorization: String,
        @Body requestBody: RequestBody
    ): Response<ResponseBody>
}