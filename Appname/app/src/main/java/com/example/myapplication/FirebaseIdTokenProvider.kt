package com.example.myapplication

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Returns the current Firebase user's ID token as an HTTP Bearer value.
 *
 * The Firebase SDK handles token refresh when the cached ID token is close
 * to expiry. No Google account password or Google OAuth access token is sent
 * to the Flask API.
 */
object FirebaseIdTokenProvider {

    suspend fun getBearerToken(): String =
        suspendCancellableCoroutine { continuation ->

            val user = FirebaseAuth.getInstance().currentUser
            if (user == null) {
                continuation.resumeWithException(
                    IllegalStateException("Firebase 로그인이 필요합니다.")
                )
                return@suspendCancellableCoroutine
            }

            user.getIdToken(false)
                .addOnSuccessListener { result ->
                    if (!continuation.isActive) {
                        return@addOnSuccessListener
                    }

                    val idToken = result.token
                    if (idToken.isNullOrBlank()) {
                        continuation.resumeWithException(
                            IllegalStateException("Firebase ID 토큰을 발급받지 못했습니다.")
                        )
                    } else {
                        continuation.resume("Bearer $idToken")
                    }
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) {
                        continuation.resumeWithException(error)
                    }
                }
        }
}