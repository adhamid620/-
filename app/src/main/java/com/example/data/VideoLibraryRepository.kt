package com.example.data

import android.content.Context
import android.net.Uri
import com.example.model.CameraMotion
import com.example.model.ColorTone
import com.example.model.VideoChapterPlan
import com.example.model.VideoProductionPlan
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedVideoProject(
    val id: Long,
    val title: String,
    val prompt: String,
    val mediaStoreUri: Uri,
    val displayFileName: String,
    val thumbnailPath: String,
    val durationSeconds: Int,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val publishDescription: String,
    val hashtags: List<String>,
    val chapters: List<VideoChapterPlan>,
    val createdAtMillis: Long
)

class VideoLibraryRepository(private val context: Context) {

    private val dao = CineDatabase.getInstance(context).videoProjectDao()

    fun observeVideos(): Flow<List<VideoProjectEntity>> = dao.observeAll()

    suspend fun saveProducedVideo(
        prompt: String,
        plan: VideoProductionPlan,
        mediaStoreUri: Uri,
        displayFileName: String,
        thumbnailPath: String,
        width: Int,
        height: Int,
        fileSizeBytes: Long
    ): SavedVideoProject {
        val chaptersJson = serializeChapters(plan.chapters)
        val hashtagsJoined = plan.hashtags.joinToString(" ")
        val now = System.currentTimeMillis()
        val entity = VideoProjectEntity(
            title = plan.videoTitle,
            prompt = prompt,
            mediaStoreUri = mediaStoreUri.toString(),
            displayFileName = displayFileName,
            thumbnailPath = thumbnailPath,
            durationSeconds = plan.totalDurationSeconds,
            width = width,
            height = height,
            fileSizeBytes = fileSizeBytes,
            publishDescription = plan.publishDescription,
            hashtagsJoined = hashtagsJoined,
            chaptersJson = chaptersJson,
            createdAtMillis = now
        )
        val id = dao.insert(entity)
        return entity.copy(id = id).toDomain()
    }

    suspend fun deleteVideo(project: SavedVideoProject) {
        dao.deleteById(project.id)
        runCatching { context.contentResolver.delete(project.mediaStoreUri, null, null) }
        runCatching { File(project.thumbnailPath).delete() }
    }

    private fun serializeChapters(chapters: List<VideoChapterPlan>): String {
        val arr = JSONArray()
        chapters.forEach { ch ->
            arr.put(
                JSONObject().apply {
                    put("index", ch.index)
                    put("title", ch.title)
                    put("startSeconds", ch.startSeconds)
                    put("durationSeconds", ch.durationSeconds)
                    put("cameraMotion", ch.cameraMotion.name)
                    put("colorTone", ch.colorTone.name)
                    put("scenePrompt", ch.scenePrompt)
                    put("narration", ch.narration)
                    put("captions", JSONArray(ch.captions))
                }
            )
        }
        return arr.toString()
    }

    companion object {
        fun VideoProjectEntity.toDomain(): SavedVideoProject {
            val chapters = parseChapters(chaptersJson)
            return SavedVideoProject(
                id = id,
                title = title,
                prompt = prompt,
                mediaStoreUri = Uri.parse(mediaStoreUri),
                displayFileName = displayFileName,
                thumbnailPath = thumbnailPath,
                durationSeconds = durationSeconds,
                width = width,
                height = height,
                fileSizeBytes = fileSizeBytes,
                publishDescription = publishDescription,
                hashtags = hashtagsJoined.split(" ").filter { it.isNotBlank() },
                chapters = chapters,
                createdAtMillis = createdAtMillis
            )
        }

        private fun parseChapters(json: String): List<VideoChapterPlan> {
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val caps = o.optJSONArray("captions") ?: JSONArray()
                    VideoChapterPlan(
                        index = o.optInt("index", i),
                        title = o.optString("title"),
                        startSeconds = o.optInt("startSeconds"),
                        durationSeconds = o.optInt("durationSeconds", 1),
                        cameraMotion = CameraMotion.fromWire(o.optString("cameraMotion")),
                        colorTone = ColorTone.fromWire(o.optString("colorTone")),
                        scenePrompt = o.optString("scenePrompt"),
                        narration = o.optString("narration"),
                        captions = (0 until caps.length()).map { caps.optString(it) }
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
