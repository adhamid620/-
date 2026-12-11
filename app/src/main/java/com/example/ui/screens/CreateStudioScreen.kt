package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.VideoAspectRatio
import com.example.model.VideoDurationPreset
import com.example.model.VideoQuality
import com.example.model.formatTimecode
import com.example.ui.ProductionUiState
import com.example.ui.theme.AmberGold
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioSurfaceHighest
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

private val promptInspirationPresets = listOf(
    "وثائقي سينمائي ملهم يشرح أسرار الصورة وعمقها بأسلوب درامي مشوق",
    "قصة هادئة للتأمل والتركيز مع سرد تحفيزي ومشاهد بطيئة مريحة",
    "مراجعة احترافية جذابة جاهزة للنشر على يوتيوب مع تقسيم فصول واضح",
    "فيديو قصصي غامض يبني التشويق تدريجياً حتى الخاتمة"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateStudioScreen(
    selectedImageUri: Uri?,
    promptText: String,
    selectedDuration: VideoDurationPreset,
    selectedAspectRatio: VideoAspectRatio,
    selectedQuality: VideoQuality,
    enableAiScenes: Boolean,
    enableVoiceover: Boolean,
    productionState: ProductionUiState,
    onImageSelected: (Uri?) -> Unit,
    onPromptChanged: (String) -> Unit,
    onDurationSelected: (VideoDurationPreset) -> Unit,
    onAspectRatioSelected: (VideoAspectRatio) -> Unit,
    onQualitySelected: (VideoQuality) -> Unit,
    onToggleAiScenes: (Boolean) -> Unit,
    onToggleVoiceover: (Boolean) -> Unit,
    onGenerateClicked: () -> Unit,
    onRetryWithoutAiScenes: () -> Unit,
    onCancelRender: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onImageSelected(uri) }
    )

    val isProducing = productionState is ProductionUiState.Producing

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioObsidian),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Studio Banner
            StudioHeroHeader()

            // Error Alert Banner if failed
            AnimatedVisibility(
                visible = productionState is ProductionUiState.Error,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val err = productionState as? ProductionUiState.Error
                if (err != null) {
                    ErrorBannerCard(
                        message = err.message,
                        canRetryWithoutAiScenes = err.canRetryWithoutAiScenes,
                        onRetry = onGenerateClicked,
                        onRetryWithoutAiScenes = onRetryWithoutAiScenes,
                        onDismiss = onDismissError
                    )
                }
            }

            // Live Render Progress Card when Producing
            AnimatedVisibility(
                visible = productionState is ProductionUiState.Producing,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val producing = productionState as? ProductionUiState.Producing
                if (producing != null) {
                    RenderProgressCard(
                        progress = producing.progress,
                        onCancel = onCancelRender
                    )
                }
            }

            // Step 1: Image Picker
            SectionCard(
                title = stringResource(R.string.step_pick_image),
                icon = Icons.Filled.PhotoLibrary
            ) {
                if (selectedImageUri == null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .testTag("pick_image_button")
                            .clickable(enabled = !isProducing) {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        color = StudioSurfaceHighest,
                        border = BorderStroke(1.5.dp, AmberGold.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(AmberGold.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = stringResource(R.string.pick_image_cta),
                                    tint = AmberGold,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.pick_image_cta),
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioTextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "يدعم جميع الصور عالية الدقة بدون صلاحيات إضافية",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioTextSecondary
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                        ) {
                            AsyncImage(
                                model = selectedImageUri,
                                contentDescription = "الصورة المختارة للفيديو",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                                color = StudioObsidian.copy(alpha = 0.78f),
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Text(
                                    text = "${selectedAspectRatio.labelAr} • ${selectedQuality.labelAr}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isProducing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("pick_image_button"),
                            border = BorderStroke(1.dp, StudioOutline)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = stringResource(R.string.change_image_cta))
                        }
                    }
                }
            }

            // Step 2: Prompt Input
            SectionCard(
                title = stringResource(R.string.step_prompt),
                icon = Icons.Filled.AutoAwesome
            ) {
                OutlinedTextField(
                    value = promptText,
                    onValueChange = onPromptChanged,
                    enabled = !isProducing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("prompt_input"),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.prompt_hint),
                            color = StudioTextSecondary.copy(alpha = 0.7f)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AmberGold,
                        unfocusedBorderColor = StudioOutline,
                        focusedContainerColor = StudioSurfaceHighest,
                        unfocusedContainerColor = StudioSurfaceHighest,
                        focusedTextColor = StudioTextPrimary,
                        unfocusedTextColor = StudioTextPrimary
                    ),
                    shape = RoundedCornerShape(14.dp)
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "اقتراحات سريعة للمطالبة:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioTextSecondary
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    promptInspirationPresets.forEach { preset ->
                        FilterChip(
                            selected = promptText == preset,
                            onClick = { if (!isProducing) onPromptChanged(preset) },
                            label = {
                                Text(
                                    text = preset.take(28) + "...",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = StudioSurfaceHighest,
                                labelColor = StudioTextSecondary,
                                selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                                selectedLabelColor = AmberGold
                            )
                        )
                    }
                }
            }

            // Step 3: Duration, Quality, Aspect Ratio & Audio Settings
            SectionCard(
                title = stringResource(R.string.step_settings),
                icon = Icons.Filled.HighQuality
            ) {
                // Duration
                SettingGroupLabel(icon = Icons.Filled.Timer, label = stringResource(R.string.duration_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoDurationPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedDuration == preset,
                            onClick = { if (!isProducing) onDurationSelected(preset) },
                            label = { Text(preset.labelAr) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = StudioSurfaceHighest,
                                labelColor = StudioTextSecondary,
                                selectedContainerColor = AmberGold,
                                selectedLabelColor = StudioObsidian
                            )
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Aspect ratio
                SettingGroupLabel(icon = Icons.Outlined.AspectRatio, label = stringResource(R.string.aspect_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = selectedAspectRatio == ratio,
                            onClick = { if (!isProducing) onAspectRatioSelected(ratio) },
                            label = { Text("${ratio.labelAr} (${ratio.platformHintAr})") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = StudioSurfaceHighest,
                                labelColor = StudioTextSecondary,
                                selectedContainerColor = ElectricCyan,
                                selectedLabelColor = StudioObsidian
                            )
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Quality
                SettingGroupLabel(icon = Icons.Filled.HighQuality, label = stringResource(R.string.quality_label))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoQuality.entries.forEach { quality ->
                        FilterChip(
                            selected = selectedQuality == quality,
                            onClick = { if (!isProducing) onQualitySelected(quality) },
                            label = { Text(quality.labelAr) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = StudioSurfaceHighest,
                                labelColor = StudioTextSecondary,
                                selectedContainerColor = AmberGold,
                                selectedLabelColor = StudioObsidian
                            )
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Voiceover toggle
                ToggleRow(
                    icon = Icons.Filled.RecordVoiceOver,
                    title = stringResource(R.string.voiceover_label),
                    subtitle = stringResource(R.string.voiceover_desc),
                    checked = enableVoiceover,
                    enabled = !isProducing,
                    onCheckedChange = onToggleVoiceover
                )

                Spacer(Modifier.height(10.dp))

                // Optional Nano Banana AI scene variation toggle
                ToggleRow(
                    icon = Icons.Filled.AutoAwesome,
                    title = stringResource(R.string.ai_scenes_label),
                    subtitle = stringResource(R.string.ai_scenes_desc),
                    checked = enableAiScenes,
                    enabled = !isProducing,
                    onCheckedChange = onToggleAiScenes
                )
            }

            // Primary Generate Action Button
            Button(
                onClick = onGenerateClicked,
                enabled = !isProducing && selectedImageUri != null && promptText.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("generate_video_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmberGold,
                    contentColor = StudioObsidian,
                    disabledContainerColor = StudioSurfaceHighest,
                    disabledContentColor = StudioTextSecondary
                ),
                contentPadding = PaddingValues(horizontal = 20.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.MovieCreation,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isProducing) {
                        "جاري الإنتاج والحفظ في جهازك..."
                    } else {
                        "إنتاج وتحميل الفيديو (${selectedDuration.badgeText})"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun StudioHeroHeader() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(RoundedCornerShape(22.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_hero),
            contentDescription = "استوديو إنتاج الفيديو",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            StudioObsidian.copy(alpha = 0.25f),
                            StudioObsidian.copy(alpha = 0.92f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = AmberGold.copy(alpha = 0.2f),
                shape = RoundedCornerShape(99.dp),
                border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.5f))
            ) {
                Text(
                    text = stringResource(R.string.studio_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberGold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Text(
                text = stringResource(R.string.studio_headline),
                style = MaterialTheme.typography.headlineSmall,
                color = StudioTextPrimary
            )
            Text(
                text = stringResource(R.string.studio_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = StudioTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurface),
        border = BorderStroke(1.dp, StudioOutline.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AmberGold,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioTextPrimary
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingGroupLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ElectricCyan,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = StudioTextPrimary
        )
    }
}

@Composable
private fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = StudioSurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = StudioTextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioTextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = StudioObsidian,
                    checkedTrackColor = AmberGold,
                    uncheckedTrackColor = StudioSurfaceHighest
                )
            )
        }
    }
}

@Composable
private fun RenderProgressCard(
    progress: com.example.model.RenderProgress,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
        border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.7f))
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
                    text = progress.stageTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = ElectricCyan,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(progress.fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = AmberGold
                )
            }
            Text(
                text = progress.stageDetail,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioTextPrimary
            )
            LinearProgressIndicator(
                progress = { progress.fraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = AmberGold,
                trackColor = StudioSurfaceHighest
            )
            if (progress.totalFrames > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "إطار ${progress.currentFrame} / ${progress.totalFrames}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioTextSecondary
                    )
                    if (progress.estimatedRemainingSeconds > 0) {
                        Text(
                            text = "المتبقي ~ ${formatTimecode(progress.estimatedRemainingSeconds)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioTextSecondary
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cancel_render_button"),
                border = BorderStroke(1.dp, StudioOutline)
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.cancel_render_cta))
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    canRetryWithoutAiScenes: Boolean,
    onRetry: () -> Unit,
    onRetryWithoutAiScenes: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = "تعذر إكمال الإنتاج",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = StudioTextSecondary)
                }
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioTextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = StudioObsidian)
                ) {
                    Text("إعادة المحاولة")
                }
                if (canRetryWithoutAiScenes) {
                    OutlinedButton(onClick = onRetryWithoutAiScenes) {
                        Text("إنتاج بالصورة الأساسية")
                    }
                }
            }
        }
    }
}
