package com.example.model

enum class VideoAspectRatio(
    val labelAr: String,
    val platformHintAr: String,
    val width720: Int,
    val height720: Int,
    val width1080: Int,
    val height1080: Int
) {
    LANDSCAPE_16_9(
        labelAr = "16:9 أفقي",
        platformHintAr = "يوتيوب / فيسبوك",
        width720 = 1280,
        height720 = 720,
        width1080 = 1920,
        height1080 = 1080
    ),
    PORTRAIT_9_16(
        labelAr = "9:16 طولي",
        platformHintAr = "تيك توك / ريلز / شورتس",
        width720 = 720,
        height720 = 1280,
        width1080 = 1080,
        height1080 = 1920
    ),
    SQUARE_1_1(
        labelAr = "1:1 مربع",
        platformHintAr = "إنستغرام / إكس",
        width720 = 720,
        height720 = 720,
        width1080 = 1080,
        height1080 = 1080
    )
}

enum class VideoQuality(val labelAr: String, val bitrateBps: Int) {
    FHD_1080P("1080p Full HD", 8_000_000),
    HD_720P("720p HD", 4_500_000)
}

enum class VideoDurationPreset(val seconds: Int, val labelAr: String, val badgeText: String) {
    FIFTEEN_MIN(900, "15 دقيقة (كامل)", "15:00"),
    FIVE_MIN(300, "5 دقائق", "05:00"),
    ONE_MIN(60, "1 دقيقة (معاينة سريعة)", "01:00")
}

enum class CameraMotion {
    ZOOM_IN,
    ZOOM_OUT,
    PAN_LEFT,
    PAN_RIGHT,
    DRIFT_UP,
    KEN_BURNS_FOCUS;

    companion object {
        fun fromWire(value: String): CameraMotion =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: KEN_BURNS_FOCUS
    }
}

enum class ColorTone {
    CINEMATIC_WARM,
    COOL_NOIR,
    GOLDEN_HOUR,
    VIBRANT_VIVID,
    DRAMATIC_CONTRAST;

    companion object {
        fun fromWire(value: String): ColorTone =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: CINEMATIC_WARM
    }
}

data class VideoChapterPlan(
    val index: Int,
    val title: String,
    val startSeconds: Int,
    val durationSeconds: Int,
    val cameraMotion: CameraMotion,
    val colorTone: ColorTone,
    val scenePrompt: String,
    val narration: String,
    val captions: List<String>
)

data class VideoProductionPlan(
    val videoTitle: String,
    val publishDescription: String,
    val hashtags: List<String>,
    val visualMood: String,
    val totalDurationSeconds: Int,
    val chapters: List<VideoChapterPlan>
)

data class RenderProgress(
    val stageTitle: String,
    val stageDetail: String,
    val fraction: Float,
    val currentFrame: Int = 0,
    val totalFrames: Int = 0,
    val estimatedRemainingSeconds: Int = 0
)

fun formatTimecode(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
