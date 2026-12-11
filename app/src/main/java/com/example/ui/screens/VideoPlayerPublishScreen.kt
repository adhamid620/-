package com.example.ui.screens

import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.SavedVideoProject
import com.example.model.formatFileSize
import com.example.model.formatTimecode
import com.example.ui.theme.AmberGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceHighest
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoPlayerPublishScreen(
    project: SavedVideoProject,
    onExportCopy: (Uri, Uri) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var isPrepared by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var currentMs by remember { mutableIntStateOf(0) }
    var totalMs by remember { mutableIntStateOf(project.durationSeconds * 1000) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var sliderDragPos by remember { mutableFloatStateOf(-1f) }

    val saveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
        onResult = { destUri ->
            if (destUri != null) {
                onExportCopy(project.mediaStoreUri, destUri)
            }
        }
    )

    // Poll playback position
    LaunchedEffect(isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            mediaPlayer?.let { mp ->
                runCatching {
                    if (mp.isPlaying) {
                        currentMs = mp.currentPosition
                        if (mp.duration > 0) totalMs = mp.duration
                    }
                }
            }
            delay(250L)
        }
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2000L)
            copiedFeedback = false
        }
    }

    DisposableEffect(project.mediaStoreUri) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    val aspectRatioFloat = (project.width.toFloat() / project.height.coerceAtLeast(1).toFloat())
        .coerceIn(0.56f, 1.85f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("player_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "العودة",
                        tint = StudioTextPrimary
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.watch_and_publish_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioTextPrimary
                    )
                    Text(
                        text = project.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Video Player Surface
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Black),
                border = BorderStroke(1.dp, StudioOutline)
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspectRatioFloat)
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(
                                            surfaceTexture: SurfaceTexture,
                                            w: Int,
                                            h: Int
                                        ) {
                                            val surface = Surface(surfaceTexture)
                                            val mp = MediaPlayer().apply {
                                                setSurface(surface)
                                                setOnPreparedListener { preparedMp ->
                                                    isPrepared = true
                                                    totalMs = preparedMp.duration.coerceAtLeast(1000)
                                                    preparedMp.start()
                                                    isPlaying = true
                                                }
                                                setOnCompletionListener {
                                                    isPlaying = false
                                                    currentMs = totalMs
                                                }
                                                setOnErrorListener { _, what, extra ->
                                                    playerError = "تعذر تشغيل الفيديو ($what/$extra)"
                                                    isPlaying = false
                                                    true
                                                }
                                            }
                                            try {
                                                mp.setDataSource(ctx, project.mediaStoreUri)
                                                mp.prepareAsync()
                                                mediaPlayer = mp
                                            } catch (e: Exception) {
                                                playerError = e.localizedMessage ?: "تعذر تحميل ملف الفيديو."
                                                mp.release()
                                            }
                                        }

                                        override fun onSurfaceTextureSizeChanged(
                                            surface: SurfaceTexture,
                                            w: Int,
                                            h: Int
                                        ) = Unit

                                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                            runCatching {
                                                mediaPlayer?.stop()
                                                mediaPlayer?.release()
                                            }
                                            mediaPlayer = null
                                            isPrepared = false
                                            isPlaying = false
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable {
                                    val mp = mediaPlayer ?: return@clickable
                                    if (!isPrepared) return@clickable
                                    if (mp.isPlaying) {
                                        mp.pause()
                                        isPlaying = false
                                    } else {
                                        mp.start()
                                        isPlaying = true
                                    }
                                }
                        )

                        if (playerError != null) {
                            Text(
                                text = playerError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else if (!isPlaying && isPrepared) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(StudioObsidian.copy(alpha = 0.72f))
                                    .clickable {
                                        mediaPlayer?.start()
                                        isPlaying = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "تشغيل",
                                    tint = AmberGold,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }
                    }

                    // Player Controls
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StudioSurface)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        val effectivePos = if (sliderDragPos >= 0f) {
                            sliderDragPos
                        } else {
                            currentMs.toFloat().coerceIn(0f, totalMs.toFloat().coerceAtLeast(1f))
                        }

                        Slider(
                            value = effectivePos,
                            onValueChange = { sliderDragPos = it },
                            onValueChangeFinished = {
                                val target = sliderDragPos.toInt()
                                sliderDragPos = -1f
                                currentMs = target
                                mediaPlayer?.seekTo(target)
                            },
                            valueRange = 0f..totalMs.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = AmberGold,
                                activeTrackColor = AmberGold,
                                inactiveTrackColor = StudioSurfaceHighest
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatTimecode(currentMs / 1000)} / ${formatTimecode(totalMs / 1000)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioTextSecondary
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val target = (currentMs - 10_000).coerceAtLeast(0)
                                        currentMs = target
                                        mediaPlayer?.seekTo(target)
                                    }
                                ) {
                                    Icon(Icons.Filled.Replay10, contentDescription = "رجوع 10 ثواني", tint = StudioTextPrimary)
                                }
                                IconButton(
                                    onClick = {
                                        val mp = mediaPlayer ?: return@IconButton
                                        if (!isPrepared) return@IconButton
                                        if (mp.isPlaying) {
                                            mp.pause()
                                            isPlaying = false
                                        } else {
                                            mp.start()
                                            isPlaying = true
                                        }
                                    },
                                    modifier = Modifier.testTag("player_play_pause")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (isPlaying) "إيقاف" else "تشغيل",
                                        tint = AmberGold,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val target = (currentMs + 10_000).coerceAtMost(totalMs)
                                        currentMs = target
                                        mediaPlayer?.seekTo(target)
                                    }
                                ) {
                                    Icon(Icons.Filled.Forward10, contentDescription = "تقديم 10 ثواني", tint = StudioTextPrimary)
                                }
                            }

                            IconButton(
                                onClick = {
                                    val nextMuted = !isMuted
                                    isMuted = nextMuted
                                    val vol = if (nextMuted) 0f else 1f
                                    mediaPlayer?.setVolume(vol, vol)
                                }
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (isMuted) "إلغاء الكتم" else "كتم الصوت",
                                    tint = StudioTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Saved on device & Publish actions
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = StudioSurface),
                border = BorderStroke(1.dp, StudioEmerald.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = StudioEmerald
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.saved_on_device_badge),
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioEmerald
                            )
                            Text(
                                text = "${project.width}×${project.height} • 24 FPS • ${formatFileSize(project.fileSizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioTextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val shareText = buildString {
                                    appendLine(project.title)
                                    appendLine()
                                    appendLine(project.publishDescription)
                                    if (project.hashtags.isNotEmpty()) {
                                        appendLine()
                                        append(project.hashtags.joinToString(" "))
                                    }
                                }
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, project.mediaStoreUri)
                                    putExtra(Intent.EXTRA_SUBJECT, project.title)
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "مشاركة ونشر الفيديو"))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_video_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AmberGold,
                                contentColor = StudioObsidian
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.share_publish_cta),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = { saveCopyLauncher.launch(project.displayFileName) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_copy_button"),
                            border = BorderStroke(1.dp, StudioOutline),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.save_copy_cta),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Chapter Timeline Jump Chips
            if (project.chapters.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = StudioSurface),
                    border = BorderStroke(1.dp, StudioOutline.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "فصول الفيديو (اضغط للانتقال السريع)",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioTextPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            project.chapters.forEach { chapter ->
                                val active = (currentMs / 1000) in chapter.startSeconds until (chapter.startSeconds + chapter.durationSeconds)
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        val seekTargetMs = chapter.startSeconds * 1000
                                        currentMs = seekTargetMs
                                        mediaPlayer?.seekTo(seekTargetMs)
                                    },
                                    label = {
                                        Text("${formatTimecode(chapter.startSeconds)} • ${chapter.title}")
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = StudioSurfaceElevated,
                                        labelColor = StudioTextSecondary,
                                        selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                        selectedLabelColor = ElectricCyan
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // AI Ready-to-Publish Kit
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = StudioSurface),
                border = BorderStroke(1.dp, StudioOutline.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "بيانات النشر الجاهزة (يوتيوب / تيك توك / ريلز)",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Surface(
                        color = StudioSurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = project.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = AmberGold
                            )
                            Text(
                                text = project.publishDescription,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioTextSecondary
                            )
                            if (project.hashtags.isNotEmpty()) {
                                Text(
                                    text = project.hashtags.joinToString(" "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ElectricCyan
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val fullKit = buildString {
                                appendLine(project.title)
                                appendLine()
                                appendLine(project.publishDescription)
                                if (project.hashtags.isNotEmpty()) {
                                    appendLine()
                                    append(project.hashtags.joinToString(" "))
                                }
                            }
                            clipboard.setText(AnnotatedString(fullKit))
                            copiedFeedback = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, StudioOutline)
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (copiedFeedback) "تم النسخ بنجاح!" else stringResource(R.string.copy_publish_kit_cta)
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
