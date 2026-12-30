package com.tomato.clock.ui.screens.lecture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.lecture.CropBox
import com.tomato.clock.domain.lecture.LectureActivity
import com.tomato.clock.domain.lecture.LectureCheckpointStore
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.QuestionAutoCropper
import com.tomato.clock.domain.chat.ChatReplayCodec
import com.tomato.clock.domain.chat.ChatReplayKind
import com.tomato.clock.domain.lecture.LectureOutlineItem
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureSource
import com.tomato.clock.domain.lecture.LectureStage
import com.tomato.clock.domain.lecture.LectureStageStatus
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.domain.lecture.PerspectiveCorners
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LiquidGlassBackdrop
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** 0.3.0 AI 讲题页：输入/拍题 → 五阶段自动化 → 动画+语音同步授课 */
@Composable
fun LectureScreen(
    initialQuestion: String,
    initialSubject: String = "",
    autoStart: Boolean = false,
    onClose: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    /** 0.4.4：AI 讲题是原 AI 对话的另一个视图；-1=不是从对话打开 */
    chatScopeType: Int = -1,
    chatScopeId: Long = 0L,
    chatSubjectName: String = "",
    /** 0.4.7：「再听一次」传入上一课快照；为空则按原来的读题/备课流程 */
    replayLesson: LectureLesson? = null
) {
    val context = LocalContext.current
    val container = context.applicationContext.appContainer
    val vm: LectureViewModel = viewModel {
        LectureViewModel(
            container.lecturePipeline,
            inheritedSelection = { container.aiClient.currentModelSelection() },
            // 0.4.66：断点落盘——进程被杀后恢复，已完成阶段不重复计费
            checkpointStore = container.lectureCheckpointStore
        )
    }
    val state by vm.state.collectAsState()
    val p = rememberGlassPalette()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var textInput by rememberSaveable { mutableStateOf(initialQuestion) }
    var imageBase64 by remember { mutableStateOf<String?>(null) }
    var imagePreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var imageNotice by remember { mutableStateOf<String?>(null) }
    var inputError by remember { mutableStateOf<String?>(null) }
    var imageBusy by remember { mutableStateOf(false) }
    var conversationContext by remember { mutableStateOf("") }
    var writtenLessonAt by rememberSaveable(replayLesson?.createdAt) { mutableStateOf(replayLesson?.createdAt ?: 0L) }
    // 0.4.17：选图 / 拍照后先出预裁框；sourceBitmap 保留原图供「重新裁剪」
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropAutoBox by remember { mutableStateOf(CropBox.FULL) }
    var cropDialogOpen by remember { mutableStateOf(false) }
    var cropIsNew by remember { mutableStateOf(false) }
    // 0.4.26：四角透视矫正（斜拍/弯折试卷）
    var perspectiveOpen by remember { mutableStateOf(false) }


    fun applyPrepared(prep: PreparedImage) {
        imageBase64 = prep.base64
        imagePreview = prep.bitmap.asImageBitmap()
        imageNotice = "已选择题目图片，点「开始讲题」会先读题（多模态模型优先，失败再用 OCR）"
        inputError = null
    }

    /** 0.4.17：按归一化裁剪框裁出题目区域并编码（base64 JPEG），同时作为预览 */
    fun applyCropAndEncode(box: CropBox) {
        val src = sourceBitmap
        cropDialogOpen = false
        if (src == null || src.isRecycled) return
        scope.launch {
            imageBusy = true
            val prep = withContext(Dispatchers.IO) { cropAndPrepare(src, box) }
            imageBusy = false
            if (prep != null) applyPrepared(prep) else imageNotice = "裁剪失败，请重试或直接使用整图"
        }
    }

    fun applyPerspectiveAndEncode(corners: PerspectiveCorners) {
        val src = sourceBitmap
        perspectiveOpen = false
        cropDialogOpen = false
        if (src == null || src.isRecycled) return
        scope.launch {
            imageBusy = true
            val prep = withContext(Dispatchers.IO) { warpAndPrepare(src, corners) }
            imageBusy = false
            if (prep != null) {
                applyPrepared(prep)
                imageNotice = "已按四角透视矫正，点「开始讲题」会先读题并让你确认题干"
            } else {
                imageNotice = "透视矫正失败，请重试或改用矩形裁剪/整图"
            }
        }
    }

    fun loadPickedImage(uri: Uri, failureText: String) {
        scope.launch {
            imageBusy = true
            val bmp = withContext(Dispatchers.IO) { decodeQuestionBitmap(context, uri) }
            val box = if (bmp != null) withContext(Dispatchers.IO) { detectCropBox(bmp) } else CropBox.FULL
            imageBusy = false
            if (bmp != null) {
                sourceBitmap = bmp
                cropAutoBox = box
                cropIsNew = true
                cropDialogOpen = true
            } else {
                imageNotice = failureText
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        StrictExternalFlow.end()
        if (uri != null && !imageBusy) {
            loadPickedImage(uri, "图片读取失败，请换一张图或直接输入题目")
        }
    }
    // 0.4.16：拍照改为全分辨率（旧 TakePicturePreview 只给缩略图，OCR 根本读不清），并先申请相机权限
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        StrictExternalFlow.end()
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (ok && uri != null) {
            loadPickedImage(uri, "照片读取失败，请重拍或改用相册选图")
        }
    }
    val launchCamera: () -> Unit = {
        val uri = runCatching { createCameraUri(context) }.getOrNull()
        if (uri == null) {
            imageNotice = "无法创建拍照文件，请改用相册选图"
        } else {
            pendingCameraUri = uri
            imageNotice = null
            StrictExternalFlow.begin()
            runCatching { cameraLauncher.launch(uri) }.onFailure {
                StrictExternalFlow.end()
                imageNotice = "相机不可用：${it.message ?: "启动失败"}，请改用相册选图"
            }
        }
    }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) launchCamera() else imageNotice = "未授予相机权限，可在系统设置里允许后重试，或从相册选图"
    }

    val resetToInput: () -> Unit = {
        val original = state.originalText
        vm.reset()
        imageBase64 = null
        imagePreview = null
        imageNotice = null
        inputError = null
        sourceBitmap = null
        cropDialogOpen = false
        cropIsNew = false
        textInput = original
    }

    val startLecture: () -> Unit = {
        inputError = null
        if (textInput.isBlank() && imageBase64 == null) {
            inputError = "先输入题目，或从相册选一张题图"
        } else if (imageBase64 != null) {
            // 0.4.25：有图先只读题，识别出的题面交给用户核对/修改后再进入规范题
            vm.prepareRead(textInput, imageBase64, initialSubject, conversationContext)
        } else {
            vm.run(textInput, imageBase64, initialSubject, conversationContext)
        }
    }

    LaunchedEffect(chatScopeType, chatScopeId, chatSubjectName, replayLesson?.createdAt) {
        if (chatScopeType >= 0) {
            conversationContext = withContext(Dispatchers.IO) {
                runCatching {
                    container.contextAssembler.lectureConversationFacts(chatScopeType, chatScopeId, chatSubjectName)
                }.getOrDefault("")
            }
        }
        if (replayLesson != null) {
            // 0.4.7：再听一次直接载入原教案快照，不重新跑 AI 流水线，也不重复写回摘要
            writtenLessonAt = replayLesson.createdAt
            vm.loadReplayLesson(replayLesson)
        } else if (initialQuestion.isNotBlank()) {
            // 0.4.70：带入了新题（如待办对话 AI 调用讲题）——先丢弃磁盘恢复的旧课断点，
            // 否则旧 READY 状态会让新题既不开讲、界面还显示上一道旧题
            textInput = initialQuestion
            vm.startNewQuestion(initialQuestion, initialSubject, conversationContext, auto = autoStart)
        }
    }

    // 0.4.4：讲题完成 → 把教案摘要写回原 AI 对话（同一对话，不是孤立会话）；用 lesson.createdAt 防重复写入
    LaunchedEffect(state.phase, state.lesson?.createdAt, state.generationComplete, chatScopeType, chatScopeId) {
        if (state.phase == LecturePhase.READY && state.generationComplete && chatScopeType >= 0) {
            val lesson = state.lesson ?: return@LaunchedEffect
            if (!lesson.demo && writtenLessonAt != lesson.createdAt) {
                writtenLessonAt = lesson.createdAt
                val messageId = container.pomodoroContainer.chatRepository.append(
                    chatScopeType, chatScopeId, ChatRoles.ASSISTANT,
                    lectureChatSummary(lesson), System.currentTimeMillis()
                )
                runCatching {
                    container.pomodoroContainer.chatRepository.updateReplay(
                        messageId, ChatReplayKind.LECTURE, ChatReplayCodec.encodeLecture(lesson)
                    )
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LiquidGlassBackdrop(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            // 0.4.43：板书授课时隐藏外层顶栏，让整个顶部随页面滚动
            var boardOpen by remember(state.lesson?.createdAt) { mutableStateOf(false) }
            if (!(boardOpen && state.phase == LecturePhase.READY && state.lesson != null)) {
            GlassTopbar(
                title = "AI 讲题",
                subtitle = if (chatScopeType >= 0) "原 AI 对话的讲题视图 · 历史与资料已共享" else "读题 · 规范题 · 检索 · 备课 · 板书讲解",
                onBack = onClose,
                trailing = {
                    when {
                        state.phase == LecturePhase.READY -> GlassPillButton(text = "重新出题", onClick = resetToInput)
                        state.phase == LecturePhase.INPUT && onOpenSettings != null ->
                            GlassPillButton(text = "配置 OCR", onClick = onOpenSettings)
                    }
                }
            )
            }
            when (state.phase) {
                LecturePhase.INPUT -> LectureInputPage(
                    text = textInput,
                    onTextChange = { textInput = it; if (inputError != null) inputError = null },
                    imagePreview = imagePreview,
                    imageBusy = imageBusy,
                    imageNotice = imageNotice,
                    inputError = inputError,
                    onPickGallery = { if (!imageBusy) { StrictExternalFlow.begin(); galleryLauncher.launch("image/*") } },
                    onTakePhoto = {
                        if (!imageBusy) {
                            if (cameraGranted) launchCamera()
                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onClearImage = {
                        imageBase64 = null
                        imagePreview = null
                        imageNotice = null
                        sourceBitmap = null
                        cropDialogOpen = false
                    },
                    onRecrop = {
                        if (sourceBitmap != null && !imageBusy) {
                            cropIsNew = false
                            cropDialogOpen = true
                        }
                    },
                    onStart = startLecture,
                    onDemo = { inputError = null; vm.loadDemo() },
                    onOpenSettings = onOpenSettings,
                    onDemoGeometry = { inputError = null; vm.loadGeometryDemo() },
                    onDemoSolid = { inputError = null; vm.loadSolidDemo() }
                )
                LecturePhase.RUNNING -> LectureRunningPage(state, onCancel = resetToInput)
                LecturePhase.CONFIRM -> LectureConfirmPage(
                    state = state,
                    onConfirm = { vm.confirmRead(it) },
                    onBack = { vm.backToInput() }
                )
                LecturePhase.ERROR -> LectureErrorPage(
                    state = state,
                    onRetry = { vm.retry() },
                    onEdit = resetToInput,
                    onDemo = { vm.loadDemo() },
                    onOpenSettings = onOpenSettings
                )
                LecturePhase.READY -> {
                    val lesson = state.lesson
                    if (lesson != null) {
                        key(lesson.createdAt, lesson.title, lesson.demo) {
                            LectureResultPage(
                                lesson = lesson, state = state, p = p,
                                onOpenUrl = { url -> runCatching { uriHandler.openUri(url) }.onFailure { Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show() } },
                                onBackToEdit = resetToInput,
                                onRetry = { vm.retry() },
                                onConfused = { vm.markConfused(it) },
                                onAsk = { step, q -> vm.askQuestion(step, q) },
                                onAnswerQuiz = { q, opt -> vm.answerQuiz(q, opt) },
                                onRequestVariant = { vm.requestVariant() },
                                onToggleVariant = { vm.toggleVariantAnswer() },
                                onClearTutorError = { vm.clearTutorError() },
                                onAnswerWarmup = { i, o -> vm.answerWarmup(i, o) },
                                onAnswerWarmupNote = { i, n -> vm.answerWarmupNote(i, n) },
                                onOpenTeachBack = { vm.openTeachBack() },
                                onCloseTeachBack = { vm.closeTeachBack() },
                                onSubmitTeachBackStep = { vm.submitTeachBackStep(it) },
                                onGenerateTeachBackWork = { vm.generateTeachBackWork() },
                                onBeginEditParagraph = { vm.beginEditParagraph(it) },
                                onCancelEditParagraph = { vm.cancelEditParagraph() },
                                onSaveParagraph = { i, t -> vm.saveParagraph(i, t) },
                                onBoardOpenChange = { boardOpen = it }
                            )
                        }
                    } else {
                        LectureRunningPage(state, onCancel = resetToInput)
                    }
                }
            }
        }
    }
    val cropSource = sourceBitmap
    if (cropDialogOpen && cropSource != null && !cropSource.isRecycled) {
        LectureCropDialog(
            bitmap = cropSource,
            autoBox = cropAutoBox,
            onConfirm = { box -> applyCropAndEncode(box) },
            onUseFull = { applyCropAndEncode(CropBox.FULL) },
            onPerspective = {
                cropDialogOpen = false
                perspectiveOpen = true
            },
            onDismiss = {
                if (cropIsNew) applyCropAndEncode(CropBox.FULL) else cropDialogOpen = false
            }
        )
    }
    if (perspectiveOpen && cropSource != null && !cropSource.isRecycled) {
        LecturePerspectiveDialog(
            bitmap = cropSource,
            initial = PerspectiveCorners.fromBox(cropAutoBox),
            onConfirm = { corners -> applyPerspectiveAndEncode(corners) },
            onDismiss = { perspectiveOpen = false; cropDialogOpen = true }
        )
    }
}

/* ------------------------------ image helpers ------------------------------ */

private data class PreparedImage(val base64: String, val bitmap: Bitmap)

/** 0.4.17：解码图片 → 纠正 EXIF 方向 → 限制长边 2048（既够裁剪也防 OOM）。 */
private fun decodeQuestionBitmap(context: Context, uri: Uri): Bitmap? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val bytes = input.readBytes()
        val decoded = decodeSampled(bytes) ?: return@use null
        val oriented = applyExifOrientation(bytes, decoded)
        val maxSide = 2048
        val longSide = maxOf(oriented.width, oriented.height)
        if (longSide > maxSide) {
            val ratio = maxSide.toFloat() / longSide
            val scaled = Bitmap.createScaledBitmap(
                oriented,
                (oriented.width * ratio).toInt().coerceAtLeast(1),
                (oriented.height * ratio).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== oriented) oriented.recycle()
            scaled
        } else {
            oriented
        }
    }
} catch (_: Throwable) {
    null
}

private fun decodeSampled(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    val longSide = maxOf(bounds.outWidth, bounds.outHeight)
    // 0.4.65：解码上限从 ~3200px 收紧到 ~2048px（48MP 原图此前峰值内存 60-70MB，低端机会 OOM）
    while (longSide / (sample * 2) >= 1024) sample *= 2
    // 0.4.65：解码 OOM 时逐级加倍 inSampleSize 重试，不再把大图 OOM 吞成「图片读取失败」
    var attempt = sample
    while (true) {
        val options = BitmapFactory.Options().apply { inSampleSize = attempt }
        try {
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: OutOfMemoryError) {
            if (longSide / (attempt * 2) < 64) return null
            attempt *= 2
            runCatching { System.gc() }
        }
    }
}

/** 0.4.17：相机 / 相册图片可能有 EXIF 旋转，读题前先摆正（否则题图是横的，识别率骤降）。 */
private fun applyExifOrientation(bytes: ByteArray, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
            .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
    val normal = android.media.ExifInterface.ORIENTATION_NORMAL
    if (orientation == normal || orientation == android.media.ExifInterface.ORIENTATION_UNDEFINED) return bitmap
    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        else -> return bitmap
    }
    val rotated = runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrNull() ?: return bitmap
    if (rotated !== bitmap) bitmap.recycle()
    return rotated
}

/** 0.4.17：自动识别题目内容包围盒（缩到 240 像素采样算亮度，纯函数部分可单测）。 */
private fun detectCropBox(bitmap: Bitmap): CropBox = try {
    val longSide = maxOf(bitmap.width, bitmap.height)
    val scale = 240f / longSide
    val sw = (bitmap.width * scale).toInt().coerceAtLeast(2)
    val sh = (bitmap.height * scale).toInt().coerceAtLeast(2)
    val small = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, sw, sh, true) else bitmap
    try {
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val lum = IntArray(pixels.size) { i ->
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
        QuestionAutoCropper.detect(lum, small.width, small.height)
    } finally {
        if (small !== bitmap) small.recycle()
    }
} catch (_: Throwable) {
    CropBox.FULL
}

/** 0.4.17：按裁剪框裁出题目区域再编码（长边 1600 / JPEG 85），供读题模型或 OCR 使用。 */
private fun cropAndPrepare(source: Bitmap, box: CropBox): PreparedImage? = try {
    val b = box.clamped()
    val x = (b.left * source.width).toInt().coerceIn(0, source.width - 1)
    val y = (b.top * source.height).toInt().coerceIn(0, source.height - 1)
    val w = ((b.right - b.left) * source.width).toInt().coerceAtLeast(1).coerceAtMost(source.width - x)
    val h = ((b.bottom - b.top) * source.height).toInt().coerceAtLeast(1).coerceAtMost(source.height - y)
    val cropped = if (x == 0 && y == 0 && w == source.width && h == source.height) {
        source
    } else {
        Bitmap.createBitmap(source, x, y, w, h)
    }
    // 0.4.25：返回的 bitmap 会作为预览被 Compose 持续绘制，绝不能在这里回收；
    // 只有“临时裁剪图”且未被复用为返回值时才释放，否则会出现 Canvas: recycled bitmap 崩溃。
    val prep = prepareImageFromBitmap(cropped)
    if (cropped !== source && prep.bitmap !== cropped) cropped.recycle()
    prep
} catch (_: Throwable) {
    null
}

/** 相机全分辨率照片写入 cache 后交给系统相机 App（0.4.16 FileProvider，不再用缩略图预览）。 */
private fun createCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File.createTempFile("question-", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private fun prepareImageFromBitmap(source: Bitmap, maxSide: Int = 1600): PreparedImage {
    val w = source.width; val h = source.height
    val scaled = if (maxOf(w, h) > maxSide) {
        val ratio = maxSide.toFloat() / maxOf(w, h).toFloat()
        Bitmap.createScaledBitmap(source, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    } else source
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
    // 0.4.25：不再回收 source——它可能是原图（「重新裁剪」还要用），也可能就是返回值（预览正在绘制）
    return PreparedImage(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP), scaled)
}

/** 0.4.26：四角透视矫正后编码——只送单题，长边放到 2048，保住公式小字与上下标。 */
private fun warpAndPrepare(source: Bitmap, corners: PerspectiveCorners): PreparedImage? = try {
    val warped = warpPerspective(source, corners, maxSide = 2048) ?: return null
    val prep = prepareImageFromBitmap(warped, maxSide = 2048)
    if (prep.bitmap !== warped) warped.recycle()
    prep
} catch (_: Throwable) {
    null
}

/* ------------------------------ input page ------------------------------ */

@Composable
private fun LectureInputPage(
    text: String, onTextChange: (String) -> Unit,
    imagePreview: ImageBitmap?, imageBusy: Boolean, imageNotice: String?, inputError: String?,
    onPickGallery: () -> Unit, onTakePhoto: () -> Unit, onClearImage: () -> Unit,
    onStart: () -> Unit, onDemo: () -> Unit, onOpenSettings: (() -> Unit)?,
    onRecrop: (() -> Unit)? = null,
    onDemoGeometry: () -> Unit = {}, onDemoSolid: () -> Unit = {}
) {
    val p = rememberGlassPalette()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text("把题目交给我，", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 30.sp, lineHeight = 37.sp, color = p.text)
            Text("一步一步讲明白。", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 30.sp, lineHeight = 37.sp, color = p.accent)
            Spacer(Modifier.height(6.dp))
            Text("不是直接甩答案：先读题、重写规范题、联网查知识，再备课，然后一步一步讲板书给你看。", fontSize = 12.5.sp, lineHeight = 20.sp, color = p.muted)
        }

        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), strong = true) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassBadge("读题", InkToneKind.Accent)
                    Spacer(Modifier.width(8.dp))
                    Text("输入题目文字，或选一张题图", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.weight(1f))
                    Text("选图后可裁剪题目", fontSize = 10.sp, color = p.muted)
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp).semantics { contentDescription = "题目文本输入" },
                    placeholder = { Text("把题目输入或粘贴在这里…\n例：已知函数 f(x)=x^2-4x+3，x∈[0,3]，求最值。", fontSize = 13.5.sp, lineHeight = 21.sp) },
                    minLines = 4, maxLines = 8,
                    shape = RoundedCornerShape(16.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = p.text, fontSize = 15.sp, lineHeight = 23.sp)
                )
                if (imagePreview != null) {
                    Box(Modifier.fillMaxWidth().heightIn(max = 210.dp).clip(RoundedCornerShape(16.dp)).background(p.codeFill)) {
                        Image(bitmap = imagePreview, contentDescription = "题目图片预览", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(190.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("已选题目图片", fontSize = 11.sp, color = p.accent)
                        Spacer(Modifier.weight(1f))
                        if (onRecrop != null) {
                            Text("重新裁剪", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !imageBusy, onClick = onRecrop).padding(6.dp))
                        }
                        Text("清除图片", fontSize = 11.5.sp, color = p.muted, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClearImage).padding(6.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassPillButton(text = "从相册选图", onClick = onPickGallery, enabled = !imageBusy, leadingGlyph = "▣")
                    GlassPillButton(text = "拍照", onClick = onTakePhoto, enabled = !imageBusy, leadingGlyph = "◉")
                    if (imageBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                    }
                }
                if (imageNotice != null && inputError == null) {
                    Text(imageNotice, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                if (inputError != null) {
                    Text(inputError, fontSize = 12.sp, lineHeight = 18.sp, color = p.accent)
                }
                GlassPrimaryButton(text = "开始讲题", onClick = onStart, modifier = Modifier.fillMaxWidth().height(46.dp), enabled = !imageBusy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("不知道配置 OCR？", fontSize = 11.sp, color = p.muted)
                    Spacer(Modifier.width(4.dp))
                    Text("OCR 设置", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = onOpenSettings != null) { onOpenSettings?.invoke() }.padding(4.dp))
                    Spacer(Modifier.weight(1f))
                    Text("不选图片可跳过 OCR", fontSize = 10.5.sp, color = p.muted)
                }
            }
        }

        GlassSurface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(onClick = onDemo),
            shape = RoundedCornerShape(24.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("看示例：二次函数最值", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text)
                    Spacer(Modifier.height(3.dp))
                    Text("不用 AI 与网络，直接体验 7 步板书讲解", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                Spacer(Modifier.width(8.dp))
                Text("→", fontSize = 20.sp, color = p.accent)
            }
        }
        GlassSurface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(onClick = onDemoGeometry),
            shape = RoundedCornerShape(24.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("看示例：动态几何 · 中位线", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text)
                    Spacer(Modifier.height(3.dp))
                    Text("讲过 A 作平行线就当场画出来：倍长中线、构造全等、平行四边形逐句生成", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                Spacer(Modifier.width(8.dp))
                Text("→", fontSize = 20.sp, color = p.accent)
            }
        }
        GlassSurface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(onClick = onDemoSolid),
            shape = RoundedCornerShape(24.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("看示例：3D 立体 · 二面角", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text)
                    Spacer(Modifier.height(3.dp))
                    Text("直三棱柱可自由拖动旋转，讲到哪个面就把哪个面铺成半透明高亮", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                Spacer(Modifier.width(8.dp))
                Text("→", fontSize = 20.sp, color = p.accent)
            }
        }
        Text("提示：讲题是一个多步流程，生成教案会调用主 AI 两次并可能联网检索；若图片读题失败，可改用文字输入。", fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/* ------------------------------ stage rail ------------------------------ */

@Composable
private fun StageRail(state: LectureUiState, phase: LecturePhase) {
    val p = rememberGlassPalette()
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        LectureStage.values().forEachIndexed { idx, stage ->
            val status = when {
                stage == LectureStage.TEACH && phase == LecturePhase.READY -> LectureStageStatus.RUNNING
                else -> state.stages[stage]
            }
            val tone = when (status) {
                LectureStageStatus.DONE -> p.accent
                LectureStageStatus.RUNNING -> p.accent
                LectureStageStatus.FAILED -> InkTone.Warning
                null -> p.muted.copy(alpha = 0.65f)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier.size(25.dp).clip(CircleShape)
                        .background(if (status == LectureStageStatus.RUNNING) p.accent.copy(alpha = 0.25f) else p.chipFill)
                        .border(1.dp, tone.copy(alpha = if (status == null) 0.4f else 0.75f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when (status) {
                            LectureStageStatus.DONE -> "✓"
                            LectureStageStatus.RUNNING -> "●"
                            LectureStageStatus.FAILED -> "!"
                            null -> "${idx + 1}"
                        },
                        fontSize = if (status == LectureStageStatus.RUNNING) 9.sp else 10.sp,
                        color = tone, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(4.dp))
                val duration = state.stageDurationsMs[stage]
                val label = if (duration != null && duration >= 1000L) "${stage.label} ${duration / 1000}s" else stage.label
                Text(label, fontSize = 10.5.sp, color = if (status == null) p.muted.copy(alpha = 0.7f) else p.text, maxLines = 1)
            }
        }
    }
}

/** 0.4.17：活动时间线时间显示（mm:ss）。 */
private fun formatElapsed(ms: Long): String {
    val sec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
}

/* ------------------------------ confirm page ------------------------------ */

/**
 * 0.4.25：题干确认页——识别完先让用户核对/修改题面，再进入规范题与求解。
 * 题面错一个数字，后面的规范化、求解、检索、分镜全会白跑，所以这里必须给一次人工闸门。
 */
@Composable
private fun LectureConfirmPage(
    state: LectureUiState,
    onConfirm: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = rememberGlassPalette()
    var edited by remember(state.confirmText) { mutableStateOf(state.confirmText) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "确认题干",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = p.text
                    )
                    Spacer(Modifier.width(8.dp))
                    GlassBadge(text = state.readEngine.ifBlank { "未知引擎" })
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "识别可能出错，尤其是数字、符号与上下标。请先检查下面的题面，改好后点「确认并开始讲解」。",
                    fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
                )
                if (state.confirmUnsure.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "模型标注的不确定位置，请重点核对：" + state.confirmUnsure.joinToString("、"),
                        fontSize = 12.sp, lineHeight = 18.sp, color = p.accent
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = edited,
                    onValueChange = { edited = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                    minLines = 8,
                    placeholder = { Text("识别出的题面为空，请手动输入题目", fontSize = 13.sp) },
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassPrimaryButton(
                        text = "确认并开始讲解",
                        onClick = { onConfirm(edited) },
                        enabled = edited.isNotBlank()
                    )
                    GlassPillButton(text = "返回重选", onClick = onBack)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "确认后的题面会作为本次讲解的正文；之后的规范题、求解与分镜都基于它。",
                    fontSize = 11.sp, lineHeight = 16.sp, color = p.muted
                )
            }
        }
    }
}

/* ------------------------------ running page ------------------------------ */

@Composable
private fun LectureRunningPage(state: LectureUiState, onCancel: (() -> Unit)? = null) {
    val p = rememberGlassPalette()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StageRail(state, LecturePhase.RUNNING)
        val stage = state.activeStage ?: state.stages.entries.lastOrNull { it.value == LectureStageStatus.RUNNING }?.key
            ?: state.stages.entries.lastOrNull { it.value == LectureStageStatus.DONE }?.key
        val elapsedSec = (state.liveElapsedMs / 1000L).toInt()
        val allStages = LectureStage.values()
        val stageIndex = stage?.let { allStages.indexOf(it) }?.coerceAtLeast(0) ?: 0
        val planned = state.plannedSteps
        val prepareFraction = if (planned > 0) (state.generatedSteps.toFloat() / planned).coerceIn(0f, 1f) else 0f
        val overall = ((stageIndex + if (stage == LectureStage.PREPARE) prepareFraction else 0f) / allStages.size).coerceIn(0f, 1f)
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = p.accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("正在${stage?.label ?: "讲题"}…", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
                        Text(
                            when (stage) {
                                LectureStage.READ -> "读取题目文字，必要时调用多模态模型 / OCR 识别题图"
                                LectureStage.NORMALIZE -> "重写题目、补齐条件，整理成规范题并独立求解"
                                LectureStage.RETRIEVE -> "联网检索相关知识点与常用解法"
                                LectureStage.PREPARE -> "备课：编排教学步骤、旁白与数学动画分镜"
                                else -> "整理讲题方案"
                            },
                            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted, modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                    if (elapsedSec > 0) {
                        Text("$elapsedSec s", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                // 0.4.17：真实整体进度 = 已完成环节 + 备课环节按已写分镜步数折算
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.chipFill)) {
                    Box(
                        Modifier.fillMaxWidth(overall.coerceAtLeast(0.04f)).height(4.dp)
                            .clip(CircleShape).background(p.accent)
                    )
                }
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "环节 ${stageIndex + 1}/${allStages.size}" +
                            if (stage == LectureStage.PREPARE && planned > 0) " · 已写 ${state.generatedSteps}/$planned 步" else "",
                        fontSize = 10.5.sp, color = p.muted
                    )
                    Spacer(Modifier.weight(1f))
                    Text("已用时 ${elapsedSec}s", fontSize = 10.5.sp, color = p.muted)
                }
                Spacer(Modifier.height(10.dp))
                // 0.4.17：当前真实等待状态（流水线按 1.1 秒节拍推送「已等待 X 秒」）
                Text(
                    state.liveHeadline.ifBlank { "正在等 AI 返回这一阶段的初稿" },
                    fontSize = 13.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = p.text
                )
                if (state.liveDetail.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(state.liveDetail, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                // 0.4.17：真实流程时间线——每个 AI 请求 / 检索 / 重试的开始与结果都逐条列出
                val timeline = state.activities.takeLast(10)
                if (timeline.isNotEmpty()) {
                    Spacer(Modifier.height(11.dp))
                    Text("真实流程", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                    Spacer(Modifier.height(5.dp))
                    timeline.forEachIndexed { index, item ->
                        val isLast = index == timeline.lastIndex
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                            Text(formatElapsed(item.atMs), fontSize = 10.sp, color = p.muted, modifier = Modifier.width(34.dp))
                            Text(
                                when {
                                    item.failed -> "!"
                                    item.done -> "✓"
                                    else -> "●"
                                },
                                fontSize = 10.sp,
                                color = if (item.failed) InkTone.Warning else p.accent,
                                modifier = Modifier.width(14.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.text,
                                    fontSize = 11.5.sp, lineHeight = 17.sp,
                                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        item.failed -> InkTone.Warning
                                        isLast -> p.text
                                        else -> p.muted
                                    },
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                                if (item.detail.isNotBlank()) {
                                    Text(
                                        item.detail,
                                        fontSize = 10.sp, lineHeight = 15.sp,
                                        color = p.muted.copy(alpha = 0.85f),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                // 0.4.56：SSE 流式输出预览——不再干等整段 JSON，AI 写到哪就显示到哪
                if (state.streamStage != null && (state.streamBody.isNotBlank() || state.streamLines.isNotEmpty())) {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(p.chipFill)
                            .border(1.dp, PencilPenSoft.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("✎", fontSize = 11.sp, color = PencilPen)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                state.streamTitle.ifBlank { "AI 正在边写边出" },
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                                modifier = Modifier.weight(1f)
                            )
                            Text("${state.streamChars} 字", fontSize = 10.sp, color = p.muted)
                        }
                        if (state.streamLines.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            state.streamLines.forEach { line ->
                                Text(
                                    line,
                                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.text.copy(alpha = 0.9f),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (state.streamBody.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                state.streamBody.takeLast(360),
                                fontSize = 11.5.sp, lineHeight = 19.sp,
                                fontFamily = FontFamily.Serif,
                                color = p.text.copy(alpha = 0.86f),
                                maxLines = 7, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (elapsedSec >= 45) {
                    Spacer(Modifier.height(9.dp))
                    Text(
                        if (elapsedSec >= 120) "已经等了一段时间：AI 可能排到了长队，可以继续等，或取消后换一个更快的模型重试。"
                        else "备课通常需要 20–60 秒：这一步要把整节课的分镜一次写完，请稍等，页面不会卡死。",
                        fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
                    )
                }
                if (onCancel != null) {
                    Spacer(Modifier.height(10.dp))
                    GlassPillButton(text = "取消本次备课", onClick = onCancel, leadingGlyph = "✕")
                }
            }
        }
        val readText = state.ocrText.trim().ifBlank { state.originalText.trim() }
        if (readText.isNotBlank() && state.problem == null) {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(if (state.ocrText.isNotBlank()) "OCR 读题" else "读题", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(readText.take(500), fontSize = 14.sp, lineHeight = 23.sp, color = p.text, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        state.problem?.let { ProblemCard(problem = it, ocrText = state.ocrText, p = p) }
        if (state.sources.isNotEmpty() || state.retrievalNote.isNotBlank()) {
            SourcesCard(note = state.retrievalNote, sources = state.sources, onOpenUrl = {}, p = p)
        }
        if (state.outline.isNotEmpty()) OutlineCard(outline = state.outline, lesson = state.lesson, p = p)
    }
}

/* ------------------------------ error page ------------------------------ */

@Composable
private fun LectureErrorPage(
    state: LectureUiState, onRetry: () -> Unit, onEdit: () -> Unit, onDemo: () -> Unit, onOpenSettings: (() -> Unit)?
) {
    val p = rememberGlassPalette()
    val msg = state.errorMessage ?: "讲题流程中断，请重试"
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StageRail(state, LecturePhase.ERROR)
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassBadge("未完成", InkToneKind.Warning)
                    Spacer(Modifier.width(8.dp))
                    Text("中断在「${state.errorStage?.label ?: "讲题"}」", fontSize = 12.5.sp, color = p.muted)
                }
                Text(msg, fontSize = 14.sp, lineHeight = 23.sp, color = p.text)
                if (state.originalText.isNotBlank()) {
                    Text("原题：" + state.originalText.take(160), fontSize = 11.5.sp, lineHeight = 19.sp, color = p.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (onOpenSettings != null) {
                    GlassPillButton(text = "前往 AI / OCR 设置", onClick = onOpenSettings, leadingGlyph = "⚙")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassPrimaryButton(text = "重试", onClick = onRetry, modifier = Modifier.weight(1f).height(42.dp))
            GlassPillButton(text = "返回修改题目", onClick = onEdit)
        }
        GlassSurface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onDemo),
            shape = RoundedCornerShape(22.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("先看示例：二次函数最值", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                Text("→", fontSize = 18.sp, color = p.accent)
            }
        }
        Text("提示：讲题依赖主 AI 配置；OCR 读题还需要在设置里单独配置视觉模型，但不配 OCR 也能直接输入文字题。", fontSize = 11.sp, lineHeight = 18.sp, color = p.muted)
    }
}

/* ------------------------------ result page ------------------------------ */

@Composable
private fun LectureResultPage(
    lesson: LectureLesson, state: LectureUiState, p: GlassPalette,
    onOpenUrl: (String) -> Unit, onBackToEdit: () -> Unit, onRetry: () -> Unit,
    onConfused: (Int) -> Unit,
    onAsk: (Int, String) -> Unit,
    onAnswerQuiz: (Int, Int) -> Unit,
    onRequestVariant: () -> Unit,
    onToggleVariant: () -> Unit,
    onClearTutorError: () -> Unit,
    onAnswerWarmup: (Int, Int) -> Unit,
    onAnswerWarmupNote: (Int, String) -> Unit,
    onOpenTeachBack: () -> Unit,
    onCloseTeachBack: () -> Unit,
    onSubmitTeachBackStep: (String) -> Unit,
    onGenerateTeachBackWork: () -> Unit,
    onBeginEditParagraph: (Int) -> Unit,
    onCancelEditParagraph: () -> Unit,
    onSaveParagraph: (Int, String) -> Unit,
    onBoardOpenChange: (Boolean) -> Unit
) {
    var currentStep by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var askStepTarget by remember(lesson.createdAt) { mutableStateOf<Int?>(null) }
    // 0.4.40：备课完成页只留「开始授课」；点开始后进入一步一屏的板书讲解界面
    var boardOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    // 同步给外层，让外层 GlassTopbar 知道什么时候隐藏
    LaunchedEffect(boardOpen) { onBoardOpenChange(boardOpen) }
    var panelOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    var teachBackOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    var insightOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    val openAsk: (Int) -> Unit = { idx ->
        askStepTarget = idx
        currentStep = idx
        panelOpen = true
    }

    if (!boardOpen) {
        LectureReadyPanel(
            lesson = lesson,
            onStart = { boardOpen = true },
            onRetry = onRetry,
            onBackToEdit = onBackToEdit,
            progressNote = when {
                lesson.demo -> "示例课 · 本地演示（不调用 AI / 网络 / OCR）"
                !state.generationComplete && state.continuationError == null ->
                    "已写完 ${state.generatedSteps}/${state.plannedSteps.coerceAtLeast(state.generatedSteps)} 步，其余后台继续写；现在就能开始。"
                state.continuationError != null ->
                    "续写中断在「${state.errorStage?.label ?: "备课"}」，可先听已写好的 ${state.generatedSteps} 步。"
                else -> null
            }
        )
    } else {
        LectureBoardView(
            lesson = lesson,
            tutorTurns = state.tutorTurns,
            tutorBusy = state.tutorBusy,
            tutorError = state.tutorError,
            // 0.4.61：后续分镜未写完时停在「正在思考」，写完自动续播，不再提前出课堂小结
            generationComplete = state.generationComplete,
            generatedSteps = state.generatedSteps,
            plannedSteps = state.plannedSteps,
            continuationError = state.continuationError,
            onResume = onRetry,
            onAskStep = openAsk,
            // 0.4.69：随堂练习（关键知识点讲完自动推送）复用备课生成的随堂小测
            quickChecks = state.quickChecks,
            onOpenTeachBack = {
                onOpenTeachBack()
                teachBackOpen = true
            },
            onOpenInsight = { insightOpen = true },
            onExit = { boardOpen = false }
        )
    }

    if (panelOpen) {
        Dialog(
            onDismissRequest = { panelOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 48.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GlassPillButton(text = "关闭", onClick = { panelOpen = false })
                }
                Spacer(Modifier.height(8.dp))
                LectureInteractionPanel(
                    state = state,
                    currentStep = currentStep,
                    steps = lesson.steps,
                    // 0.4.52：发起追问/没听懂后收起面板，让回答直接继续写在黑板上
                    onConfused = { idx ->
                        onConfused(idx)
                        panelOpen = false
                    },
                    onAsk = { idx, question ->
                        onAsk(idx, question)
                        panelOpen = false
                    },
                    onAnswerQuiz = onAnswerQuiz,
                    onRequestVariant = onRequestVariant,
                    onToggleVariant = onToggleVariant,
                    onClearError = onClearTutorError,
                    askStep = askStepTarget,
                    onClearAskStep = { askStepTarget = null }
                )
            }
        }
    }

    if (teachBackOpen) {
        Dialog(
            onDismissRequest = { teachBackOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 48.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                LectureTeachBackCard(
                    state = state.teachBack,
                    onOpen = {},
                    onClose = { teachBackOpen = false },
                    onSubmitStep = onSubmitTeachBackStep,
                    onGenerateWork = onGenerateTeachBackWork,
                    onBeginEdit = onBeginEditParagraph,
                    onCancelEdit = onCancelEditParagraph,
                    onSaveParagraph = onSaveParagraph
                )
            }
        }
    }

    if (insightOpen) {
        Dialog(
            onDismissRequest = { insightOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 48.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GlassPillButton(text = "关闭", onClick = { insightOpen = false })
                }
                Spacer(Modifier.height(8.dp))
                LectureInsightPanel(lesson = lesson, state = state)
            }
        }
    }
}

/** 0.4.39：固定在顶部的原题锚点，始终告诉学生「我在讲哪道题」。 */
@Composable
private fun ProblemAnchorBar(problem: LectureProblem, p: GlassPalette) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.accent.copy(alpha = 0.10f))
            .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassBadge("原题", InkToneKind.Accent)
        Spacer(Modifier.width(8.dp))
        Text(
            MathPretty.pretty(problem.normalizedText.replace(Regex("\\s+"), " ")),
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = p.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ProblemCard(problem: LectureProblem, ocrText: String, p: GlassPalette) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), strong = true) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("规范题", InkToneKind.Accent)
                if (problem.subject.isNotBlank()) { Spacer(Modifier.width(6.dp)); GlassTag(problem.subject, InkToneKind.Neutral) }
                if (problem.difficulty.isNotBlank()) { Spacer(Modifier.width(6.dp)); GlassTag(problem.difficulty, InkToneKind.Neutral) }
                Spacer(Modifier.weight(1f))
                Text("已重写 · 去歧义", fontSize = 10.sp, color = p.muted)
            }
            Spacer(Modifier.height(10.dp))
            Text(problem.title.ifBlank { "题目" }, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 27.sp, color = p.text)
            Spacer(Modifier.height(7.dp))
            LatexMathText(
                text = problem.normalizedText,
                dark = p.isDark,
                fontSize = 15.sp,
                lineHeight = 25.sp
            )
            if (problem.knowledgePoints.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("知识点 · " + problem.knowledgePoints.joinToString("  ·  "), fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
            }
            if (ocrText.isNotBlank() && ocrText.trim() != problem.normalizedText.trim()) {
                Spacer(Modifier.height(8.dp))
                Text("OCR 识别原文：" + ocrText.trim().take(180), fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SourcesCard(note: String, sources: List<LectureSource>, onOpenUrl: (String) -> Unit, p: GlassPalette) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("知识检索", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                Spacer(Modifier.weight(1f))
                GlassTag(if (sources.isEmpty()) "离线" else "联网 · ${sources.size} 条", if (sources.isEmpty()) InkToneKind.Neutral else InkToneKind.Info)
            }
            if (note.isNotBlank()) Text(note, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
            sources.take(4).forEachIndexed { i, s ->
                val canOpen = s.url.startsWith("http://") || s.url.startsWith("https://")
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.codeFill)
                        .clickable(enabled = canOpen) { if (canOpen) onOpenUrl(s.url) }.padding(horizontal = 11.dp, vertical = 9.dp)
                ) {
                    Text("${i + 1}. " + s.title.ifBlank { "参考来源" }, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (s.snippet.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(s.snippet.replace(Regex("\\s+"), " ").take(180), fontSize = 11.sp, lineHeight = 17.sp, color = p.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (canOpen) {
                        Spacer(Modifier.height(2.dp))
                        Text("↗ " + s.url.take(70), fontSize = 10.sp, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun OutlineCard(outline: List<LectureOutlineItem>, lesson: LectureLesson?, p: GlassPalette) {
    val items = outline.ifEmpty { lesson?.steps?.map { LectureOutlineItem(it.title, it.estimatedSeconds) }.orEmpty() }
    if (items.isEmpty()) return
    val total = items.sumOf { it.seconds.coerceIn(4, 90) }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("备课 · 教学大纲", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                Spacer(Modifier.weight(1f))
                Text("${items.size} 步 · 约 ${formatDuration(total)}", fontSize = 11.sp, color = p.muted)
            }
            Spacer(Modifier.height(8.dp))
            items.forEachIndexed { i, item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(p.chipFill).border(1.dp, p.chipBorder, CircleShape), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontSize = 13.sp, lineHeight = 19.sp, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        // 0.4.59：大纲每步带一句话要点，课程骨架一眼看懂
                        if (item.keyPoint.isNotBlank()) {
                            Text(item.keyPoint, fontSize = 10.5.sp, lineHeight = 15.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val vType = lesson?.steps?.getOrNull(i)?.visual?.type?.lowercase()
                    if (vType != null && vType != "none" && vType.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        GlassBadge(if (vType == "number_line") "数轴动画" else if (vType == "graph") "图像动画" else if (vType == "geometry") "几何动画" else "条形动画", InkToneKind.Accent)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${item.seconds.coerceIn(4, 90)}s", fontSize = 10.5.sp, color = p.muted)
                }
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 60) "${s / 60} 分 ${s % 60} 秒" else "$s 秒"
}

/** 0.4.4：讲题结束回写原 AI 对话的摘要，让聊天侧知道刚刚在同一道题上学了什么。 */
private fun lectureChatSummary(lesson: LectureLesson): String {
    val sb = StringBuilder()
    sb.append("【AI 讲题 · 已回到原对话】《${lesson.title}》\n")
    if (lesson.subject.isNotBlank()) sb.append("学科：${lesson.subject}\n")
    if (lesson.originalText.isNotBlank()) sb.append("题目：${lesson.originalText.take(500)}\n")
    if (lesson.problem.answer.isNotBlank()) sb.append("参考答案：${lesson.problem.answer.take(400)}\n")
    if (lesson.problem.keyMethod.isNotBlank()) sb.append("关键方法：${lesson.problem.keyMethod.take(300)}\n")
    if (lesson.steps.isNotEmpty()) {
        sb.append("\n讲解要点：\n")
        lesson.steps.forEachIndexed { i, step ->
            sb.append("${i + 1}. ${step.title}")
            if (step.keyPoint.isNotBlank()) sb.append(" — ${step.keyPoint}")
            sb.append("\n")
        }
    }
    sb.append("\n（共 ${lesson.steps.size} 步动画微课，讲题视图与当前聊天共享上下文；可以继续追问。）")
    return sb.toString().take(6000)
}
