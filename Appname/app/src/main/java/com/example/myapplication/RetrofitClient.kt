package com.example.myapplication

import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

object RetrofitClient {

    private const val BASE_URL =
        "https://capstone-2026-755411412293.asia-southeast1.run.app/"


    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .callTimeout(300, TimeUnit.SECONDS)
        .build()

    val api: MedicalSummaryApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .build()
            .create(MedicalSummaryApi::class.java)
    }

    // 기존 STT 코드와의 호환성을 위해 유지
    val sttApi: MedicalSummaryApi
        get() = api
}