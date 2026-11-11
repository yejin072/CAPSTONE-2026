package com.example.myapplication

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class OcrLoadingActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MedicineOcrUpload"
        private const val OCR_MAX_LONG_EDGE = 1600
        private const val OCR_JPEG_QUALITY = 90
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_loading)

        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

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
                    val originalUploadFile = copyUriToCache(uri)
                    val optimizedUploadFile = createOcrUploadImage(uri)
                    val uploadFile = optimizedUploadFile ?: originalUploadFile
                    val mimeType = if (optimizedUploadFile != null) {
                        "image/jpeg"
                    } else {
                        contentResolver.getType(uri) ?: "image/jpeg"
                    }

                    try {
                        val requestBody = uploadFile.asRequestBody(mimeType.toMediaTypeOrNull())
                        val filePart = MultipartBody.Part.createFormData(
                            "file", uploadFile.name, requestBody
                        )
                        RetrofitClient.api.sendMedicineImage(filePart)
                    } finally {
                        // Upload-only cache files. The original camera/gallery file is never changed.
                        optimizedUploadFile?.delete()
                        originalUploadFile.delete()
                    }
                }

                if (response.isSuccessful) {
                    val json = response.body()?.string()
                        ?: throw Exception("서버 응답이 비어 있습니다.")
                    val result = Gson().fromJson(json, MedicineOcrResponse::class.java)

                    if (result.medicines.isEmpty()) {
                        throw Exception("인식된 약품이 없습니다.")
                    }

                    startActivity(Intent(this@OcrLoadingActivity, OcrResultActivity::class.java).apply {
                        putExtra("medicinesJson", Gson().toJson(result.medicines))
                    })
                    finish()
                } else {
                    throw Exception("OCR 요청 실패: ${response.code()} ${response.errorBody()?.string()}")
                }
            } catch (exception: Exception) {
                Log.e(TAG, "OCR upload failed", exception)
                Toast.makeText(
                    this@OcrLoadingActivity,
                    "약품 인식에 실패했습니다: ${exception.message}",
                    Toast.LENGTH_LONG
                ).show()
                finish()
            }
        }
    }

    /** A short-lived fallback copy; it never alters the source photo. */
    private fun copyUriToCache(uri: Uri): File {
        // Keep a supported filename extension for the server when this fallback is uploaded.
        val output = File.createTempFile("medicine_original_", ".jpg", cacheDir)
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                output.outputStream().use { stream -> input.copyTo(stream) }
            } ?: throw IllegalArgumentException("이미지를 읽을 수 없습니다.")
            return output
        } catch (exception: Exception) {
            output.delete()
            throw exception
        }
    }

    /** Creates the 1600px/JPEG 90 OCR-only upload image without enlarging small images. */
    private fun createOcrUploadImage(uri: Uri): File? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: return null

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Log.w(TAG, "Unsupported or invalid image: $uri")
                return null
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            } ?: return null

            var oriented: Bitmap? = null
            var scaled: Bitmap? = null
            try {
            val orientedBitmap = applyExifOrientation(decoded, readExifOrientation(uri))
            oriented = orientedBitmap
            val longEdge = max(orientedBitmap.width, orientedBitmap.height)
            val ocrBitmap = if (longEdge > OCR_MAX_LONG_EDGE) {
                val scale = OCR_MAX_LONG_EDGE.toFloat() / longEdge
                Bitmap.createScaledBitmap(
                    orientedBitmap,
                    (orientedBitmap.width * scale).roundToInt(),
                    (orientedBitmap.height * scale).roundToInt(),
                    true
                ).also { scaled = it }
            } else {
                orientedBitmap
            }

            val output = File.createTempFile("medicine_ocr_", ".jpg", cacheDir)
            try {
                FileOutputStream(output).use { stream ->
                    check(ocrBitmap.compress(Bitmap.CompressFormat.JPEG, OCR_JPEG_QUALITY, stream)) {
                        "OCR upload JPEG encoding failed"
                    }
                }
                Log.d(TAG, "OCR upload: ${bounds.outWidth}x${bounds.outHeight} -> " +
                    "${ocrBitmap.width}x${ocrBitmap.height}, ${output.length()} bytes")
                output
            } catch (exception: Exception) {
                output.delete()
                throw exception
            }
            } finally {
                scaled?.let {
                    if (it !== oriented && !it.isRecycled) it.recycle()
                }
                oriented?.let {
                    if (it !== decoded && !it.isRecycled) it.recycle()
                }
                if (!decoded.isRecycled) decoded.recycle()
            }
        } catch (exception: Exception) {
            Log.w(TAG, "OCR upload optimization failed; using original upload", exception)
            null
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (max(width / sample, height / sample) > OCR_MAX_LONG_EDGE * 2) sample *= 2
        return sample
    }

    private fun readExifOrientation(uri: Uri): Int = try {
        contentResolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (exception: Exception) {
        Log.w(TAG, "Could not read EXIF orientation", exception)
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyExifOrientation(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    setRotate(-90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
                else -> return source
            }
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}
