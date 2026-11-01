package com.example.myapplication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.ImageButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

class MedicineCaptureActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var btnCapture: ImageButton
    private lateinit var btnBack: ImageButton
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService

    // 갤러리에서 이미지 선택
    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                val intent = Intent(this, OcrLoadingActivity::class.java)
                intent.putExtra("imageUri", uri.toString())
                startActivity(intent)
                finish()
            }
        }

    // 카메라 권한 요청
    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                Toast.makeText(this, "카메라 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_medicine_capture)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        previewView = findViewById(R.id.previewView)
        btnCapture = findViewById(R.id.btnCapture)
        btnBack = findViewById(R.id.btnBack)

        cameraExecutor = Executors.newSingleThreadExecutor()

        btnCapture.setOnClickListener {
            takePhoto()
        }

        btnBack.setOnClickListener {
            finish()
        }

        // 처음에는 카메라 대신 선택 창 표시
        showRegistrationOptions()
    }

    private fun showRegistrationOptions() {
        AlertDialog.Builder(this)
            .setTitle("처방전 등록")
            .setMessage("등록할 방법을 선택해 주세요.")
            .setPositiveButton("사진 불러오기") { _, _ ->
                galleryLauncher.launch("image/*")
            }
            .setNegativeButton("직접 촬영하기") { _, _ ->
                checkCameraPermission()
            }
            .setNeutralButton("취소") { _, _ ->
                finish()
            }
            .setCancelable(false)
            .show()
    }

    private fun checkCameraPermission() {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture =
            ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            imageCapture = ImageCapture.Builder().build()

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (e: Exception) {
                Log.e("MedicineCapture", "카메라 바인딩 실패", e)
                Toast.makeText(
                    this,
                    "카메라를 실행할 수 없습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val capture = imageCapture ?: run {
            Toast.makeText(this, "카메라 준비 중입니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val mediaDir = externalMediaDirs.firstOrNull()
        if (mediaDir == null) {
            Toast.makeText(this, "사진 저장 위치를 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val photoFile = File(
            mediaDir,
            "${System.currentTimeMillis()}.jpg"
        )

        val outputOptions =
            ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(
                    output: ImageCapture.OutputFileResults
                ) {
                    val intent = Intent(
                        this@MedicineCaptureActivity,
                        OcrLoadingActivity::class.java
                    )
                    intent.putExtra(
                        "imageUri",
                        Uri.fromFile(photoFile).toString()
                    )
                    startActivity(intent)
                    finish()
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("MedicineCapture", "촬영 실패", exception)
                    Toast.makeText(
                        this@MedicineCaptureActivity,
                        "사진 촬영에 실패했습니다.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
