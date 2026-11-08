package com.example.myapplication

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import com.google.gson.Gson
import java.io.File

class OcrLoadingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_loading)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        val imageUri = intent.getStringExtra("imageUri")

        if (imageUri == null) {
            Toast.makeText(this, "이미지를 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        uploadImage(Uri.parse(imageUri))
    }

    private fun uploadImage(uri: Uri) {
        lifecycleScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {

                    // Uri를 임시 파일로 변환
                    val imageFile = File(cacheDir, "medicine_upload.jpg")

                    contentResolver.openInputStream(uri)?.use { input ->
                        imageFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    } ?: throw Exception("이미지를 읽을 수 없습니다.")

                    // Multipart 파일 생성
                    val mimeType =
                        contentResolver.getType(uri) ?: "image/jpeg"

                    val requestBody = imageFile.asRequestBody(
                        mimeType.toMediaTypeOrNull()
                    )

                    val filePart = MultipartBody.Part.createFormData(
                        "file",
                        imageFile.name,
                        requestBody
                    )

                    // OCR API 요청
                    RetrofitClient.api.sendMedicineImage(filePart)
                }

                if (response.isSuccessful) {

                    val json = response.body()?.string()
                        ?: throw Exception("서버 응답이 비어 있습니다.")

                    val result = Gson().fromJson(
                        json,
                        MedicineOcrResponse::class.java
                    )

                    if (result.medicines.isEmpty()) {
                        throw Exception("인식된 약품이 없습니다.")
                    }

                    val intent = Intent(
                        this@OcrLoadingActivity,
                        OcrResultActivity::class.java
                    )

                    intent.putExtra(
                        "medicinesJson",
                        Gson().toJson(result.medicines)
                    )

                    startActivity(intent)
                    finish()

                } else {
                    val error = response.errorBody()?.string()
                    throw Exception("OCR 요청 실패: ${response.code()} $error")
                }

            } catch (e: Exception) {
                e.printStackTrace()

                Toast.makeText(
                    this@OcrLoadingActivity,
                    "약품 인식에 실패했습니다: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()

                finish()
            }
        }
    }
}