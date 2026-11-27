package com.example.myapplication

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response

/**
 * Calls the DUR endpoint with the current Firebase user's verified ID token.
 *
 * The caller supplies the JSON request body. AlarmSettingActivity builds it
 * from the current user's Firestore schedules and newly confirmed medicines.
 */
object DurApiClient {

    suspend fun checkDur(requestBody: RequestBody): Response<ResponseBody> {
        val authorization = FirebaseIdTokenProvider.getBearerToken()
        return RetrofitClient.api.checkDur(authorization, requestBody)
    }
}