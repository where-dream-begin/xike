package com.tomato.clock.ui.screens.note

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.note.NoteAnalyzer
import com.tomato.clock.domain.note.NoteViewModel
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import com.tomato.clock.ui.theme.InkButtonShape
import androidx.compose.ui.text.font.FontFamily

/** 012 §3.3 拍照页：CameraX 预览 + 快门 → JPEG bytes → vm.savePhoto；相机权限运行时请求 */
@Composable
fun CaptureScreen(todoId: Long?, onDone: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val container = context.appContainer
    val vm: NoteViewModel = viewModel {
        NoteViewModel(
            notePhotoRepository = container.studyContainer.notePhotoRepository,
            analyzer = NoteAnalyzer(container.aiClient, container.lectureOcrClient),
            filesDir = context.filesDir,
            now = { System.currentTimeMillis() }
        )
    }

    val previewView = remember { PreviewView(context) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var subject by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    // 首次进入请求相机权限（000 §9.0：dangerous，首次拍照时运行时请求）
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        try {
            val future = ProcessCameraProvider.getInstance(context)
            val provider = suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
                future.addListener({ cont.resume(future.get()) }, ContextCompat.getMainExecutor(context))
            }
            provider.unbindAll()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            provider.bindToLifecycle(
                lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture
            )
            capture = imageCapture
        } catch (e: Exception) {
            errorText = "相机初始化失败：${e.message}"
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(shape = InkButtonShape, onClick = onDone) { Text("返回") }
            Text(text = "拍照笔记", fontSize = 20.sp, fontFamily = FontFamily.Serif)
            Spacer(modifier = Modifier.width(48.dp))
        }
        OutlinedTextField(
            value = subject,
            onValueChange = { subject = it },
            label = { Text("学科（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (!hasPermission) {
            Text(text = "需要相机权限才能拍照", fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Button(shape = InkButtonShape, onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("去设置授权") }
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                if (errorText.isNotBlank()) {
                    Text(
                        text = errorText,
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.Center).padding(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(shape = InkButtonShape, 
                onClick = {
                    val imageCapture = capture ?: return@Button
                    errorText = ""
                    imageCapture.takePicture(
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val buffer = image.planes[0].buffer
                                val bytes = ByteArray(buffer.remaining())
                                buffer.get(bytes)
                                image.close()
                                vm.savePhoto(bytes, subject.trim(), todoId)
                                onDone()
                            }

                            override fun onError(exception: ImageCaptureException) {
                                errorText = "拍照失败：${exception.message}"
                            }
                        }
                    )
                },
                enabled = capture != null
            ) { Text(text = "拍照", fontSize = 18.sp) }
        }
    }
}
