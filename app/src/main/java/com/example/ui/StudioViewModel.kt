package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiDirectorRepository
import com.example.data.SavedVideoProject
import com.example.data.VideoLibraryRepository
import com.example.data.VideoLibraryRepository.Companion.toDomain
import com.example.model.RenderProgress
import com.example.model.VideoAspectRatio
import com.example.model.VideoDurationPreset
import com.example.model.VideoQuality
import com.example.render.Mp4VideoRenderer
import com.example.render.VideoRenderService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "StudioViewModel"

sealed interface ProductionUiState {
    data object Idle : ProductionUiState
    data class Producing(val progress: RenderProgress) : ProductionUiState
    data class Completed(val project: SavedVideoProject) : ProductionUiState
    data class Error(
        val message: String,
        val canRetryWithoutAiScenes: Boolean = false
    ) : ProductionUiState
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val aiDirector = AiDirectorRepository()
    private val videoRenderer = Mp4VideoRenderer(application)
    private val libraryRepo = VideoLibraryRepository(application)

    private val _selectedImageUri = MutableStateFlow<Uri?>(null)
    val selectedImageUri: StateFlow<Uri?> = _selectedImageUri.asStateFlow()

    private val _promptText = MutableStateFlow("")
    val promptText: StateFlow<String> = _promptText.asStateFlow()

    private val _selectedDuration = MutableStateFlow(VideoDurationPreset.FIFTEEN_MIN)
    val selectedDuration: StateFlow<VideoDurationPreset> = _selectedDuration.asStateFlow()

    private val _selectedAspectRatio = MutableStateFlow(VideoAspectRatio.LANDSCAPE_16_9)
    val selectedAspectRatio: StateFlow<VideoAspectRatio> = _selectedAspectRatio.asStateFlow()

    private val _selectedQuality = MutableStateFlow(VideoQuality.FHD_1080P)
    val selectedQuality: StateFlow<VideoQuality> = _selectedQuality.asStateFlow()

    private val _enableAiScenes = MutableStateFlow(false)
    val enableAiScenes: StateFlow<Boolean> = _enableAiScenes.asStateFlow()

    private val _enableVoiceover = MutableStateFlow(true)
    val enableVoiceover: StateFlow<Boolean> = _enableVoiceover.asStateFlow()

    private val _productionState = MutableStateFlow<ProductionUiState>(ProductionUiState.Idle)
    val productionState: StateFlow<ProductionUiState> = _productionState.asStateFlow()

    private val _activePlayerProject = MutableStateFlow<SavedVideoProject?>(null)
    val activePlayerProject: StateFlow<SavedVideoProject?> = _activePlayerProject.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    val libraryVideos: StateFlow<List<SavedVideoProject>> = libraryRepo.observeVideos()
        .map { list -> list.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var activeJob: Job? = null

    fun onImageSelected(uri: Uri?) {
        _selectedImageUri.value = uri
        if (_productionState.value is ProductionUiState.Error) {
            _productionState.value = ProductionUiState.Idle
        }
    }

    fun onPromptChanged(value: String) {
        _promptText.value = value
    }

    fun onDurationSelected(preset: VideoDurationPreset) {
        _selectedDuration.value = preset
    }

    fun onAspectRatioSelected(ratio: VideoAspectRatio) {
        _selectedAspectRatio.value = ratio
    }

    fun onQualitySelected(quality: VideoQuality) {
        _selectedQuality.value = quality
    }

    fun onToggleAiScenes(enabled: Boolean) {
        _enableAiScenes.value = enabled
    }

    fun onToggleVoiceover(enabled: Boolean) {
        _enableVoiceover.value = enabled
    }

    fun openPlayer(project: SavedVideoProject) {
        _activePlayerProject.value = project
    }

    fun closePlayer() {
        _activePlayerProject.value = null
        if (_productionState.value is ProductionUiState.Completed) {
            _productionState.value = ProductionUiState.Idle
        }
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }

    fun dismissError() {
        _productionState.value = ProductionUiState.Idle
    }

    fun startProduction(forceDisableAiScenes: Boolean = false) {
        if (forceDisableAiScenes) {
            _enableAiScenes.value = false
        }

        val imageUri = _selectedImageUri.value
        val prompt = _promptText.value.trim()
        if (imageUri == null) {
            _productionState.value = ProductionUiState.Error("يرجى اختيار صورة أولاً قبل بدء الإنتاج.")
            return
        }
        if (prompt.isEmpty()) {
            _productionState.value = ProductionUiState.Error("يرجى كتابة المطالبة (وصف الفيديو المطلوب) أولاً.")
            return
        }

        val duration = _selectedDuration.value
        val aspectRatio = _selectedAspectRatio.value
        val quality = _selectedQuality.value
        val useAiScenes = _enableAiScenes.value
        val useVoiceover = _enableVoiceover.value

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val appContext = getApplication<Application>()
            try {
                updateProgress(
                    RenderProgress(
                        stageTitle = "تحليل الصورة وكتابة السيناريو",
                        stageDetail = "يقوم الذكاء الاصطناعي بإعداد خطة ${duration.labelAr}...",
                        fraction = 0.04f
                    )
                )

                val baseBitmap = decodeBitmapFromUri(imageUri)
                val plan = aiDirector.generateProductionPlan(
                    referenceBitmap = baseBitmap,
                    userPrompt = prompt,
                    targetDurationSeconds = duration.seconds,
                    aspectRatio = aspectRatio
                )

                val chapterBitmaps = if (useAiScenes) {
                    val generated = mutableListOf<Bitmap>()
                    plan.chapters.forEachIndexed { idx, ch ->
                        updateProgress(
                            RenderProgress(
                                stageTitle = "توليد مشاهد بصرية بالذكاء الاصطناعي",
                                stageDetail = "تصميم المشهد ${idx + 1} من ${plan.chapters.size}: ${ch.title}",
                                fraction = 0.06f + ((idx + 1).toFloat() / plan.chapters.size) * 0.06f
                            )
                        )
                        val frame = aiDirector.generateChapterVariationBitmap(
                            referenceBitmap = baseBitmap,
                            scenePrompt = ch.scenePrompt,
                            aspectRatio = aspectRatio
                        )
                        generated.add(frame)
                    }
                    generated
                } else {
                    List(plan.chapters.size) { baseBitmap }
                }

                val rendered = videoRenderer.renderAndSaveToDevice(
                    plan = plan,
                    chapterBitmaps = chapterBitmaps,
                    aspectRatio = aspectRatio,
                    quality = quality,
                    enableVoiceover = useVoiceover,
                    onProgress = { progress ->
                        updateProgress(progress)
                    }
                )

                if (useAiScenes) {
                    chapterBitmaps.forEach { if (it != baseBitmap && !it.isRecycled) it.recycle() }
                }
                if (!baseBitmap.isRecycled) {
                    baseBitmap.recycle()
                }

                val savedProject = libraryRepo.saveProducedVideo(
                    prompt = prompt,
                    plan = plan,
                    mediaStoreUri = rendered.mediaStoreUri,
                    displayFileName = rendered.displayFileName,
                    thumbnailPath = rendered.thumbnailPath,
                    width = rendered.width,
                    height = rendered.height,
                    fileSizeBytes = rendered.fileSizeBytes
                )

                _productionState.value = ProductionUiState.Completed(savedProject)
                _activePlayerProject.value = savedProject
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Video generation timed out", e)
                _productionState.value = ProductionUiState.Error(
                    message = "انتهت مهلة الاتصال بخادم الذكاء الاصطناعي. يرجى المحاولة مرة أخرى.",
                    canRetryWithoutAiScenes = useAiScenes
                )
            } catch (e: CancellationException) {
                _productionState.value = ProductionUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video generation failed", e)
                val rawMessage = e.localizedMessage ?: "تعذر إكمال إنتاج الفيديو."
                _productionState.value = ProductionUiState.Error(
                    message = rawMessage,
                    canRetryWithoutAiScenes = useAiScenes
                )
            } finally {
                VideoRenderService.stop(appContext)
            }
        }
    }

    fun cancelProduction() {
        activeJob?.cancel()
        activeJob = null
        VideoRenderService.stop(getApplication())
        _productionState.value = ProductionUiState.Idle
    }

    fun deleteProject(project: SavedVideoProject) {
        viewModelScope.launch {
            libraryRepo.deleteVideo(project)
            if (_activePlayerProject.value?.id == project.id) {
                _activePlayerProject.value = null
            }
            _statusBannerMessage.value = "تم حذف الفيديو من الجهاز والمكتبة"
        }
    }

    fun exportCopyToDocumentUri(sourceUri: Uri, targetUri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val resolver = getApplication<Application>().contentResolver
                    resolver.openInputStream(sourceUri)?.use { input ->
                        resolver.openOutputStream(targetUri)?.use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    }
                    true
                } catch (e: Exception) {
                    Log.e(TAG, "Failed exporting copy", e)
                    false
                }
            }
            _statusBannerMessage.value = if (ok) {
                "تم حفظ نسخة من الفيديو في المجلد المختار بنجاح"
            } else {
                "تعذر حفظ النسخة في المجلد المختار"
            }
        }
    }

    private fun updateProgress(progress: RenderProgress) {
        _productionState.value = ProductionUiState.Producing(progress)
        VideoRenderService.updateProgress(
            context = getApplication(),
            title = progress.stageTitle,
            detail = progress.stageDetail,
            percent = (progress.fraction * 100f).roundToInt()
        )
    }

    private suspend fun decodeBitmapFromUri(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxDim = max(info.size.width, info.size.height)
                if (maxDim > 2200) {
                    val ratio = 2200f / maxDim
                    decoder.setTargetSize(
                        (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                        (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: throw IllegalStateException("تعذر قراءة الصورة المختارة.")
        }
        if (decoded.config == Bitmap.Config.ARGB_8888) {
            decoded
        } else {
            decoded.copy(Bitmap.Config.ARGB_8888, false)
        }
    }
}
