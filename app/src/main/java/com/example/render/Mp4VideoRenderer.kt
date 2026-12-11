package com.example.render

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.view.Surface
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.CameraMotion
import com.example.model.ColorTone
import com.example.model.RenderProgress
import com.example.model.VideoAspectRatio
import com.example.model.VideoChapterPlan
import com.example.model.VideoProductionPlan
import com.example.model.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "Mp4VideoRenderer"
private const val VIDEO_FPS = 24
private const val I_FRAME_INTERVAL_SEC = 2

data class RenderedVideoResult(
    val mediaStoreUri: Uri,
    val displayFileName: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val thumbnailPath: String
)

class Mp4VideoRenderer(private val context: Context) {

    private val audioSynthesizer = AudioTrackSynthesizer(context)

    suspend fun renderAndSaveToDevice(
        plan: VideoProductionPlan,
        chapterBitmaps: List<Bitmap>,
        aspectRatio: VideoAspectRatio,
        quality: VideoQuality,
        enableVoiceover: Boolean,
        onProgress: suspend (RenderProgress) -> Unit
    ): RenderedVideoResult = withContext(Dispatchers.Default) {
        val (width, height) = when (quality) {
            VideoQuality.FHD_1080P -> when (aspectRatio) {
                VideoAspectRatio.LANDSCAPE_16_9 -> aspectRatio.width1080 to aspectRatio.height1080
                VideoAspectRatio.PORTRAIT_9_16 -> aspectRatio.width1080 to aspectRatio.height1080
                VideoAspectRatio.SQUARE_1_1 -> aspectRatio.width1080 to aspectRatio.height1080
            }
            VideoQuality.HD_720P -> when (aspectRatio) {
                VideoAspectRatio.LANDSCAPE_16_9 -> aspectRatio.width720 to aspectRatio.height720
                VideoAspectRatio.PORTRAIT_9_16 -> aspectRatio.width720 to aspectRatio.height720
                VideoAspectRatio.SQUARE_1_1 -> aspectRatio.width720 to aspectRatio.height720
            }
        }

        val sessionId = UUID.randomUUID().toString().take(8)
        val tempAudioFile = File(context.cacheDir, "audio_$sessionId.mp4")
        val tempVideoFile = File(context.cacheDir, "video_$sessionId.mp4")

        val preparedBitmaps = prepareChapterBitmaps(chapterBitmaps, width, height)

        try {
            // Stage 1: Audio Track (TTS + Cinematic Ambience)
            onProgress(
                RenderProgress(
                    stageTitle = "تجهيز الصوت والتعليق الناطق",
                    stageDetail = if (enableVoiceover) "توليد السرد الصوتي والموسيقى الخلفية..." else "توليد الموسيقى الخلفية...",
                    fraction = 0.12f
                )
            )
            audioSynthesizer.synthesizeToM4a(
                plan = plan,
                enableVoiceover = enableVoiceover,
                outputAudioFile = tempAudioFile,
                onProgress = { audioProg ->
                    // Best-effort lightweight progress update
                }
            )

            // Stage 2: Video Track H.264 Encoding
            encodeVideoTrack(
                plan = plan,
                preparedBitmaps = preparedBitmaps,
                width = width,
                height = height,
                bitrate = quality.bitrateBps,
                outputVideoFile = tempVideoFile,
                onProgress = onProgress
            )

            // Stage 3: Mux Audio + Video into MediaStore Movies/CinePrompt
            onProgress(
                RenderProgress(
                    stageTitle = "دمج الصوت والصورة والحفظ",
                    stageDetail = "حفظ ملف MP4 النهائي في معرض جهازك...",
                    fraction = 0.94f
                )
            )

            val safeTitle = plan.videoTitle
                .replace(Regex("[^\\p{L}\\p{N}\\s_-]"), "")
                .trim()
                .take(36)
                .ifBlank { "CinePrompt" }
            val fileName = "${safeTitle}_${System.currentTimeMillis() / 1000}.mp4"

            val (savedUri, fileSize) = muxToMediaStore(
                videoFile = tempVideoFile,
                audioFile = tempAudioFile,
                fileName = fileName
            )

            val thumbPath = saveThumbnail(preparedBitmaps.first(), sessionId)

            onProgress(
                RenderProgress(
                    stageTitle = "اكتمل الإنتاج بنجاح!",
                    stageDetail = "الفيديو جاهز للمشاهدة والنشر من جهازك",
                    fraction = 1f
                )
            )

            RenderedVideoResult(
                mediaStoreUri = savedUri,
                displayFileName = fileName,
                fileSizeBytes = fileSize,
                width = width,
                height = height,
                thumbnailPath = thumbPath
            )
        } finally {
            preparedBitmaps.forEach { if (!it.isRecycled) it.recycle() }
            runCatching { tempAudioFile.delete() }
            runCatching { tempVideoFile.delete() }
        }
    }

    private fun prepareChapterBitmaps(
        sources: List<Bitmap>,
        targetWidth: Int,
        targetHeight: Int
    ): List<Bitmap> {
        // Pre-scale each chapter bitmap to 1.25x target bounds so Ken Burns zoom/pan stays sharp and fast
        val desiredMaxDim = (max(targetWidth, targetHeight) * 1.25f).roundToInt()
        return sources.map { src ->
            val maxSrc = max(src.width, src.height).coerceAtLeast(1)
            if (maxSrc <= desiredMaxDim + 128 && src.config == Bitmap.Config.ARGB_8888) {
                src.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                val scale = desiredMaxDim.toFloat() / maxSrc.toFloat()
                val w = (src.width * scale).roundToInt().coerceAtLeast(1)
                val h = (src.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(src, w, h, true)
            }
        }
    }

    private suspend fun encodeVideoTrack(
        plan: VideoProductionPlan,
        preparedBitmaps: List<Bitmap>,
        width: Int,
        height: Int,
        bitrate: Int,
        outputVideoFile: File,
        onProgress: suspend (RenderProgress) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_SEC)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface: Surface = encoder.createInputSurface()
        encoder.start()

        val muxer = MediaMuxer(outputVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        val totalFrames = plan.totalDurationSeconds * VIDEO_FPS
        val frameDurationUs = 1_000_000L / VIDEO_FPS
        val renderStartMs = System.currentTimeMillis()
        var useHardwareCanvas = true

        val cairoTypeface = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
            ?: Typeface.DEFAULT_BOLD

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val crossfadePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix()

        val toneFilters = ColorTone.entries.associateWith { createColorFilter(it) }

        val vignettePaint = Paint().apply {
            shader = RadialGradient(
                width / 2f,
                height / 2f,
                max(width, height) * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.argb(145, 5, 7, 12)),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val bottomScrimPaint = Paint().apply {
            shader = LinearGradient(
                0f,
                height * 0.65f,
                0f,
                height.toFloat(),
                Color.TRANSPARENT,
                Color.argb(190, 6, 8, 14),
                Shader.TileMode.CLAMP
            )
        }

        val subtitleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 11, 13, 20)
        }
        val subtitleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(110, 245, 158, 11)
        }
        val subtitleTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (min(width, height) * 0.040f).coerceIn(26f, 48f)
            typeface = cairoTypeface
        }

        val chapterPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 15, 20, 32)
        }
        val chapterAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 158, 11)
        }
        val chapterTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (min(width, height) * 0.036f).coerceIn(24f, 44f)
            typeface = cairoTypeface
        }
        val chapterSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            textSize = (min(width, height) * 0.024f).coerceIn(18f, 30f)
            typeface = cairoTypeface
        }

        var cachedSubtitleKey = ""
        var cachedSubtitleLayout: StaticLayout? = null

        val chapterRanges = plan.chapters.map { ch ->
            val startF = ch.startSeconds * VIDEO_FPS
            val endF = (ch.startSeconds + ch.durationSeconds) * VIDEO_FPS
            Triple(ch, startF, endF)
        }

        try {
            for (frameIndex in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()

                val activeTupleIdx = findChapterIndex(chapterRanges, frameIndex)
                val (chapter, chStartFrame, chEndFrame) = chapterRanges[activeTupleIdx]
                val chTotalFrames = (chEndFrame - chStartFrame).coerceAtLeast(1)
                val chProgress = ((frameIndex - chStartFrame).toFloat() / chTotalFrames.toFloat()).coerceIn(0f, 1f)

                val bmp = preparedBitmaps[activeTupleIdx.coerceIn(0, preparedBitmaps.lastIndex)]
                val prevBmp = if (activeTupleIdx > 0) {
                    preparedBitmaps[(activeTupleIdx - 1).coerceIn(0, preparedBitmaps.lastIndex)]
                } else null

                val canvas: Canvas = if (useHardwareCanvas) {
                    try {
                        inputSurface.lockHardwareCanvas()
                    } catch (e: Exception) {
                        useHardwareCanvas = false
                        inputSurface.lockCanvas(null)
                    }
                } else {
                    inputSurface.lockCanvas(null)
                }

                try {
                    canvas.drawColor(Color.BLACK)

                    // Draw main chapter image with Ken Burns transform + color grading
                    bitmapPaint.colorFilter = toneFilters[chapter.colorTone]
                    bitmapPaint.alpha = 255
                    computeKenBurnsMatrix(
                        matrix = matrix,
                        bmpWidth = bmp.width,
                        bmpHeight = bmp.height,
                        viewWidth = width,
                        viewHeight = height,
                        motion = chapter.cameraMotion,
                        progress = chProgress
                    )
                    canvas.drawBitmap(bmp, matrix, bitmapPaint)

                    // Smooth 0.75s crossfade from previous chapter at chapter start
                    val framesIntoChapter = frameIndex - chStartFrame
                    val transitionFrames = 18
                    if (prevBmp != null && framesIntoChapter < transitionFrames) {
                        val prevChapter = chapterRanges[activeTupleIdx - 1].first
                        val fadeOutAlpha = ((1f - framesIntoChapter.toFloat() / transitionFrames) * 255).roundToInt().coerceIn(0, 255)
                        crossfadePaint.colorFilter = toneFilters[prevChapter.colorTone]
                        crossfadePaint.alpha = fadeOutAlpha
                        computeKenBurnsMatrix(
                            matrix = matrix,
                            bmpWidth = prevBmp.width,
                            bmpHeight = prevBmp.height,
                            viewWidth = width,
                            viewHeight = height,
                            motion = prevChapter.cameraMotion,
                            progress = 1f
                        )
                        canvas.drawBitmap(prevBmp, matrix, crossfadePaint)
                    }

                    // Cinematic vignette & bottom scrim
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)
                    canvas.drawRect(0f, height * 0.65f, width.toFloat(), height.toFloat(), bottomScrimPaint)

                    // Chapter intro banner during first 4 seconds of each chapter
                    val introFrames = VIDEO_FPS * 4
                    if (framesIntoChapter in 0 until introFrames) {
                        val introAlpha = when {
                            framesIntoChapter < 12 -> (framesIntoChapter / 12f)
                            framesIntoChapter > introFrames - 12 -> ((introFrames - framesIntoChapter) / 12f)
                            else -> 1f
                        }.coerceIn(0f, 1f)
                        drawChapterBanner(
                            canvas = canvas,
                            width = width,
                            chapter = chapter,
                            alpha = introAlpha,
                            pillPaint = chapterPillPaint,
                            accentPaint = chapterAccentPaint,
                            titlePaint = chapterTitlePaint,
                            subPaint = chapterSubPaint
                        )
                    }

                    // Synchronized caption pill
                    if (chapter.captions.isNotEmpty()) {
                        val captionIdx = ((chProgress * chapter.captions.size).toInt())
                            .coerceIn(0, chapter.captions.lastIndex)
                        val captionText = chapter.captions[captionIdx]
                        if (captionText != cachedSubtitleKey || cachedSubtitleLayout == null) {
                            cachedSubtitleKey = captionText
                            val maxTextWidth = (width * 0.78f).roundToInt().coerceAtLeast(200)
                            cachedSubtitleLayout = StaticLayout.Builder
                                .obtain(captionText, 0, captionText.length, subtitleTextPaint, maxTextWidth)
                                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                                .setLineSpacing(4f, 1f)
                                .setMaxLines(2)
                                .build()
                        }
                        cachedSubtitleLayout?.let { layout ->
                            drawSubtitlePill(
                                canvas = canvas,
                                width = width,
                                height = height,
                                layout = layout,
                                bgPaint = subtitleBgPaint,
                                borderPaint = subtitleBorderPaint
                            )
                        }
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                // Drain available encoded frames without stalling
                drainVideoEncoder(
                    encoder = encoder,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    onTrackIndex = { idx -> trackIndex = idx; muxerStarted = true },
                    getTrackIndex = { trackIndex },
                    isMuxerStarted = { muxerStarted }
                )

                if (frameIndex % 18 == 0 || frameIndex == totalFrames - 1) {
                    val elapsedSec = ((System.currentTimeMillis() - renderStartMs) / 1000.0).coerceAtLeast(0.1)
                    val fpsActual = (frameIndex + 1) / elapsedSec
                    val remainingFrames = (totalFrames - frameIndex - 1).coerceAtLeast(0)
                    val etaSec = (remainingFrames / fpsActual.coerceAtLeast(1.0)).roundToInt()
                    val prog = 0.22f + ((frameIndex + 1).toFloat() / totalFrames) * 0.70f
                    onProgress(
                        RenderProgress(
                            stageTitle = "ريندر الفيديو عالي الجودة (${width}×${height})",
                            stageDetail = "الفصل ${activeTupleIdx + 1}/${plan.chapters.size}: ${chapter.title}",
                            fraction = prog,
                            currentFrame = frameIndex + 1,
                            totalFrames = totalFrames,
                            estimatedRemainingSeconds = etaSec
                        )
                    )
                }
            }

            encoder.signalEndOfInputStream()
            drainVideoEncoder(
                encoder = encoder,
                muxer = muxer,
                bufferInfo = bufferInfo,
                endOfStream = true,
                onTrackIndex = { idx -> trackIndex = idx; muxerStarted = true },
                getTrackIndex = { trackIndex },
                isMuxerStarted = { muxerStarted }
            )
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun drainVideoEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onTrackIndex: (Int) -> Unit,
        getTrackIndex: () -> Int,
        isMuxerStarted: () -> Boolean
    ) {
        val timeoutUs = if (endOfStream) 10_000L else 0L
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!isMuxerStarted()) {
                        val idx = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        onTrackIndex(idx)
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex) ?: continue
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size != 0 && isMuxerStarted()) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(getTrackIndex(), encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun muxToMediaStore(
        videoFile: File,
        audioFile: File,
        fileName: String
    ): Pair<Uri, Long> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CinePrompt")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = resolver.insert(collection, values)
            ?: throw IllegalStateException("تعذر إنشاء ملف الفيديو في معرض الجهاز.")

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val pfd = resolver.openFileDescriptor(itemUri, "rw")
                ?: throw IllegalStateException("تعذر فتح ملف الفيديو للكتابة.")

            pfd.use { descriptor ->
                muxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val m = muxer!!

                val videoTrackSrc = selectTrack(videoExtractor, "video/")
                val audioTrackSrc = selectTrack(audioExtractor, "audio/")

                val muxVideoTrack = if (videoTrackSrc >= 0) {
                    videoExtractor.selectTrack(videoTrackSrc)
                    m.addTrack(videoExtractor.getTrackFormat(videoTrackSrc))
                } else -1

                val muxAudioTrack = if (audioTrackSrc >= 0) {
                    audioExtractor.selectTrack(audioTrackSrc)
                    m.addTrack(audioExtractor.getTrackFormat(audioTrackSrc))
                } else -1

                m.start()

                val buffer = ByteBuffer.allocate(512 * 1024)
                val info = MediaCodec.BufferInfo()

                if (muxVideoTrack >= 0) {
                    copySamples(videoExtractor, m, muxVideoTrack, buffer, info)
                }
                if (muxAudioTrack >= 0) {
                    copySamples(audioExtractor, m, muxAudioTrack, buffer, info)
                }

                m.stop()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publishValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)
            }

            val sizeBytes = resolver.openAssetFileDescriptor(itemUri, "r")?.use { it.length } ?: 0L
            return itemUri to sizeBytes
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun selectTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        dstTrack: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(dstTrack, buffer, info)
            extractor.advance()
        }
    }

    private fun findChapterIndex(
        ranges: List<Triple<VideoChapterPlan, Int, Int>>,
        frameIndex: Int
    ): Int {
        for (i in ranges.indices) {
            if (frameIndex < ranges[i].third) return i
        }
        return ranges.lastIndex
    }

    private fun computeKenBurnsMatrix(
        matrix: Matrix,
        bmpWidth: Int,
        bmpHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        motion: CameraMotion,
        progress: Float
    ) {
        val eased = (0.5f - 0.5f * cos(PI * progress)).toFloat()
        val baseScale = max(viewWidth.toFloat() / bmpWidth, viewHeight.toFloat() / bmpHeight)

        val (scaleMult, txNorm, tyNorm) = when (motion) {
            CameraMotion.ZOOM_IN -> Triple(1.03f + 0.14f * eased, 0f, 0f)
            CameraMotion.ZOOM_OUT -> Triple(1.17f - 0.14f * eased, 0f, 0f)
            CameraMotion.PAN_LEFT -> Triple(1.14f, 0.05f - 0.10f * eased, 0f)
            CameraMotion.PAN_RIGHT -> Triple(1.14f, -0.05f + 0.10f * eased, 0f)
            CameraMotion.DRIFT_UP -> Triple(1.14f, 0f, 0.05f - 0.10f * eased)
            CameraMotion.KEN_BURNS_FOCUS -> Triple(1.05f + 0.11f * eased, -0.03f + 0.06f * eased, 0.02f - 0.04f * eased)
        }

        val totalScale = baseScale * scaleMult
        val drawnW = bmpWidth * totalScale
        val drawnH = bmpHeight * totalScale
        val dx = (viewWidth - drawnW) * 0.5f + txNorm * viewWidth
        val dy = (viewHeight - drawnH) * 0.5f + tyNorm * viewHeight

        matrix.reset()
        matrix.postScale(totalScale, totalScale)
        matrix.postTranslate(dx, dy)
    }

    private fun drawChapterBanner(
        canvas: Canvas,
        width: Int,
        chapter: VideoChapterPlan,
        alpha: Float,
        pillPaint: Paint,
        accentPaint: Paint,
        titlePaint: TextPaint,
        subPaint: TextPaint
    ) {
        val margin = width * 0.05f
        val top = width * 0.04f
        val subText = "الفصل ${chapter.index + 1}"
        val titleWidth = titlePaint.measureText(chapter.title)
        val subWidth = subPaint.measureText(subText)
        val boxWidth = (max(titleWidth, subWidth) + 72f).coerceAtMost(width * 0.84f)
        val boxHeight = titlePaint.textSize + subPaint.textSize + 44f

        val a = (alpha * 255).roundToInt().coerceIn(0, 255)
        pillPaint.alpha = (alpha * 200).roundToInt()
        accentPaint.alpha = a
        titlePaint.alpha = a
        subPaint.alpha = a

        val rect = RectF(margin, top, margin + boxWidth, top + boxHeight)
        canvas.drawRoundRect(rect, 20f, 20f, pillPaint)
        canvas.drawRoundRect(RectF(margin, top + 12f, margin + 8f, top + boxHeight - 12f), 4f, 4f, accentPaint)
        canvas.drawText(subText, margin + 26f, top + 28f + subPaint.textSize * 0.7f, subPaint)
        canvas.drawText(chapter.title, margin + 26f, top + 40f + subPaint.textSize + titlePaint.textSize * 0.8f, titlePaint)
    }

    private fun drawSubtitlePill(
        canvas: Canvas,
        width: Int,
        height: Int,
        layout: StaticLayout,
        bgPaint: Paint,
        borderPaint: Paint
    ) {
        val textW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: layout.width.toFloat()
        val padH = 36f
        val padV = 18f
        val boxW = (textW + padH * 2).coerceAtMost(width * 0.88f)
        val boxH = layout.height + padV * 2
        val left = (width - boxW) / 2f
        val bottom = height - (height * 0.06f)
        val top = bottom - boxH

        val rect = RectF(left, top, left + boxW, bottom)
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)
        canvas.drawRoundRect(rect, 22f, 22f, borderPaint)

        canvas.save()
        canvas.translate((width - layout.width) / 2f, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun createColorFilter(tone: ColorTone): ColorMatrixColorFilter {
        val cm = ColorMatrix()
        when (tone) {
            ColorTone.CINEMATIC_WARM -> cm.set(
                floatArrayOf(
                    1.08f, 0f, 0f, 0f, 8f,
                    0f, 1.02f, 0f, 0f, 4f,
                    0f, 0f, 0.92f, 0f, -4f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorTone.COOL_NOIR -> cm.set(
                floatArrayOf(
                    0.92f, 0f, 0f, 0f, -4f,
                    0f, 1.00f, 0f, 0f, 2f,
                    0f, 0f, 1.12f, 0f, 10f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorTone.GOLDEN_HOUR -> cm.set(
                floatArrayOf(
                    1.14f, 0f, 0f, 0f, 12f,
                    0f, 1.04f, 0f, 0f, 6f,
                    0f, 0f, 0.86f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorTone.VIBRANT_VIVID -> cm.setSaturation(1.22f)
            ColorTone.DRAMATIC_CONTRAST -> {
                val contrast = 1.16f
                val offset = (-0.5f * contrast + 0.5f) * 255f
                cm.set(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, offset,
                        0f, contrast, 0f, 0f, offset,
                        0f, 0f, contrast, 0f, offset,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
        }
        return ColorMatrixColorFilter(cm)
    }

    private fun saveThumbnail(bitmap: Bitmap, sessionId: String): String {
        val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
        val file = File(dir, "thumb_$sessionId.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        return file.absolutePath
    }
}
