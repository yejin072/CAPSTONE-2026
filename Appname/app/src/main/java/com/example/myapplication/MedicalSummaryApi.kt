package com.example.myapplication

import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface MedicalSummaryApi {

    @Multipart
    @POST("stt")
    suspend fun sendAudio(
        @Part file: MultipartBody.Part
    ): Response<ResponseBody>
}