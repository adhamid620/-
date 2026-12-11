package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.CameraMotion
import com.example.model.ColorTone
import com.example.model.VideoAspectRatio
import com.example.model.VideoChapterPlan
import com.example.model.VideoProductionPlan
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "AiDirectorRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class AiDirectorRepository {

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "videoTitle" to Schema.string("Compelling publishing title in the prompt's language"),
            "publishDescription" to Schema.string("SEO-ready video description for YouTube/TikTok/Reels"),
            "hashtags" to Schema.array(
                items = Schema.string(),
                description = "5 to 8 relevant hashtags including #"
            ),
            "visualMood" to Schema.string("Concise cinematic atmosphere summary"),
            "chapters" to Schema.array(
                description = "6 to 8 sequential chapters covering the full requested video duration",
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string("Short chapter title shown on screen"),
                        "durationWeight" to Schema.integer("Relative duration weight between 1 and 5"),
                        "cameraMotion" to Schema.enumeration(
                            values = CameraMotion.entries.map { it.name },
                            description = "Cinematic camera movement for this chapter"
                        ),
                        "colorTone" to Schema.enumeration(
                            values = ColorTone.entries.map { it.name },
                            description = "Color grading preset for this chapter"
                        ),
                        "scenePrompt" to Schema.string("Detailed English visual variation prompt preserving the core subject of the input image"),
                        "narration" to Schema.string("Rich spoken voiceover script for this chapter (3-5 engaging sentences in the prompt's language)"),
                        "captions" to Schema.array(
                            items = Schema.string(),
                            description = "3 to 4 crisp on-screen subtitle phrases matching the narration"
                        )
                    )
                )
            )
        )
    )

    private val directorInstruction = content {
        text(
            "You are an award-winning cinematic video director and social publishing producer. " +
                "Given a reference image and the user's prompt, craft a cohesive multi-chapter video production plan " +
                "designed to hold viewer attention across the full requested duration (such as 15 minutes). " +
                "Write videoTitle, publishDescription, hashtags, chapter titles, narration, and captions in the SAME language as the user's prompt " +
                "(Arabic if the prompt is in Arabic). Write scenePrompt in concise descriptive English suitable for image-to-image scene variation."
        )
    }

    private fun storyboardConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = storyboardSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStoryboardModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = storyboardConfig(ThinkingLevel.LOW),
            systemInstruction = directorInstruction
        )
    }

    private val fallbackStoryboardModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = storyboardConfig(ThinkingLevel.MINIMAL),
            systemInstruction = directorInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateProductionPlan(
        referenceBitmap: Bitmap,
        userPrompt: String,
        targetDurationSeconds: Int,
        aspectRatio: VideoAspectRatio
    ): VideoProductionPlan {
        val scaledForModel = scaleDownForPayload(referenceBitmap, maxDimension = 1024)
        val promptContent = content {
            image(scaledForModel)
            text(
                """
                User Video Prompt: $userPrompt
                Target Total Duration: $targetDurationSeconds seconds (${targetDurationSeconds / 60} minutes)
                Target Aspect Ratio: ${aspectRatio.labelAr}
                
                Design 6 to 8 well-paced chapters that bring this image and prompt to life for the entire $targetDurationSeconds-second video.
                """.trimIndent()
            )
        }

        val jsonString = runWithFallback(
            primary = primaryStoryboardModel,
            fallback = fallbackStoryboardModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("لم يُرجع نموذج الذكاء الاصطناعي بيانات القصة.")
        }

        return parseProductionPlan(jsonString, targetDurationSeconds)
    }

    suspend fun generateChapterVariationBitmap(
        referenceBitmap: Bitmap,
        scenePrompt: String,
        aspectRatio: VideoAspectRatio
    ): Bitmap {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            if (aspectRatio == VideoAspectRatio.LANDSCAPE_16_9) {
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .build()
            }
        }
        val imageModel = Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = config
        )
        val scaledInput = scaleDownForPayload(referenceBitmap, maxDimension = 1024)
        val response = withTimeout(IMAGE_GEN_TIMEOUT_MS) {
            imageModel.generateContent(
                content {
                    image(scaledInput)
                    text(
                        "Create a cinematic high-definition film still evolving from this reference image. " +
                            "Keep the core subject recognizable. Scene direction: $scenePrompt"
                    )
                }
            )
        }
        val imagePart = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
        return imagePart?.image
            ?: throw IllegalStateException("لم يتم إرجاع صورة للمشهد من Nano Banana.")
    }

    private fun parseProductionPlan(
        jsonString: String,
        targetDurationSeconds: Int
    ): VideoProductionPlan {
        val root = JSONObject(jsonString)
        val videoTitle = root.optString("videoTitle").ifBlank { "فيديو سينمائي" }
        val publishDescription = root.optString("publishDescription")
        val visualMood = root.optString("visualMood").ifBlank { "سينمائي احترافي" }

        val hashtags = mutableListOf<String>()
        val hashtagsArr = root.optJSONArray("hashtags") ?: JSONArray()
        for (i in 0 until hashtagsArr.length()) {
            val tag = hashtagsArr.optString(i).trim()
            if (tag.isNotEmpty()) {
                hashtags.add(if (tag.startsWith("#")) tag else "#$tag")
            }
        }

        val chaptersArr = root.optJSONArray("chapters") ?: JSONArray()
        val rawChapters = mutableListOf<RawChapter>()
        for (i in 0 until chaptersArr.length()) {
            val obj = chaptersArr.optJSONObject(i) ?: continue
            val captionsArr = obj.optJSONArray("captions") ?: JSONArray()
            val captions = (0 until captionsArr.length())
                .map { captionsArr.optString(it).trim() }
                .filter { it.isNotEmpty() }
            rawChapters.add(
                RawChapter(
                    title = obj.optString("title").ifBlank { "الفصل ${i + 1}" },
                    weight = obj.optInt("durationWeight", 2).coerceIn(1, 5),
                    cameraMotion = CameraMotion.fromWire(obj.optString("cameraMotion")),
                    colorTone = ColorTone.fromWire(obj.optString("colorTone")),
                    scenePrompt = obj.optString("scenePrompt").ifBlank { "Cinematic lighting and smooth atmosphere" },
                    narration = obj.optString("narration"),
                    captions = captions.ifEmpty { listOf(obj.optString("title")) }
                )
            )
        }

        if (rawChapters.isEmpty()) {
            rawChapters.add(
                RawChapter(
                    title = videoTitle,
                    weight = 1,
                    cameraMotion = CameraMotion.KEN_BURNS_FOCUS,
                    colorTone = ColorTone.CINEMATIC_WARM,
                    scenePrompt = "Cinematic wide shot",
                    narration = publishDescription,
                    captions = listOf(videoTitle)
                )
            )
        }

        val totalWeight = rawChapters.sumOf { it.weight }.coerceAtLeast(1)
        var accumulatedSeconds = 0
        val chapters = rawChapters.mapIndexed { index, raw ->
            val duration = if (index == rawChapters.lastIndex) {
                max(1, targetDurationSeconds - accumulatedSeconds)
            } else {
                val proportional = ((raw.weight.toDouble() / totalWeight) * targetDurationSeconds).roundToInt()
                val remainingChapters = rawChapters.size - index - 1
                proportional.coerceIn(1, max(1, targetDurationSeconds - accumulatedSeconds - remainingChapters))
            }
            val start = accumulatedSeconds
            accumulatedSeconds += duration
            VideoChapterPlan(
                index = index,
                title = raw.title,
                startSeconds = start,
                durationSeconds = duration,
                cameraMotion = raw.cameraMotion,
                colorTone = raw.colorTone,
                scenePrompt = raw.scenePrompt,
                narration = raw.narration,
                captions = raw.captions
            )
        }

        return VideoProductionPlan(
            videoTitle = videoTitle,
            publishDescription = publishDescription,
            hashtags = hashtags,
            visualMood = visualMood,
            totalDurationSeconds = targetDurationSeconds,
            chapters = chapters
        )
    }

    private fun scaleDownForPayload(source: Bitmap, maxDimension: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDimension && h <= maxDimension) return source
        val scale = maxDimension.toFloat() / max(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            source,
            (w * scale).roundToInt().coerceAtLeast(1),
            (h * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    private data class RawChapter(
        val title: String,
        val weight: Int,
        val cameraMotion: CameraMotion,
        val colorTone: ColorTone,
        val scenePrompt: String,
        val narration: String,
        val captions: List<String>
    )
}
