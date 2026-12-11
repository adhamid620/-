package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.StudioViewModel
import com.example.ui.screens.CreateStudioScreen
import com.example.ui.screens.VideoLibraryScreen
import com.example.ui.screens.VideoPlayerPublishScreen
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CinePromptTheme
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceHighest
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

private enum class StudioTab {
    CREATE,
    LIBRARY
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                CinePromptTheme {
                    CinePromptApp()
                }
            }
        }
    }
}

@Composable
fun CinePromptApp(
    viewModel: StudioViewModel = viewModel()
) {
    val selectedImageUri by viewModel.selectedImageUri.collectAsStateWithLifecycle()
    val promptText by viewModel.promptText.collectAsStateWithLifecycle()
    val selectedDuration by viewModel.selectedDuration.collectAsStateWithLifecycle()
    val selectedAspectRatio by viewModel.selectedAspectRatio.collectAsStateWithLifecycle()
    val selectedQuality by viewModel.selectedQuality.collectAsStateWithLifecycle()
    val enableAiScenes by viewModel.enableAiScenes.collectAsStateWithLifecycle()
    val enableVoiceover by viewModel.enableVoiceover.collectAsStateWithLifecycle()
    val productionState by viewModel.productionState.collectAsStateWithLifecycle()
    val libraryVideos by viewModel.libraryVideos.collectAsStateWithLifecycle()
    val activePlayerProject by viewModel.activePlayerProject.collectAsStateWithLifecycle()
    val statusBannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(StudioTab.CREATE) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBannerMessage) {
        val msg = statusBannerMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = StudioObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail && activePlayerProject == null) {
                    NavigationBar(
                        containerColor = StudioSurface,
                        contentColor = StudioTextPrimary
                    ) {
                        NavigationBarItem(
                            selected = currentTab == StudioTab.CREATE,
                            onClick = { currentTab = StudioTab.CREATE },
                            modifier = Modifier.testTag("nav_studio"),
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == StudioTab.CREATE) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome,
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AmberGold,
                                selectedTextColor = AmberGold,
                                indicatorColor = StudioSurfaceHighest,
                                unselectedIconColor = StudioTextSecondary,
                                unselectedTextColor = StudioTextSecondary
                            )
                        )
                        NavigationBarItem(
                            selected = currentTab == StudioTab.LIBRARY,
                            onClick = { currentTab = StudioTab.LIBRARY },
                            modifier = Modifier.testTag("nav_library"),
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == StudioTab.LIBRARY) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary,
                                    contentDescription = stringResource(R.string.nav_library)
                                )
                            },
                            label = { Text("${stringResource(R.string.nav_library)} (${libraryVideos.size})") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AmberGold,
                                selectedTextColor = AmberGold,
                                indicatorColor = StudioSurfaceHighest,
                                unselectedIconColor = StudioTextSecondary,
                                unselectedTextColor = StudioTextSecondary
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail && activePlayerProject == null) {
                    NavigationRail(
                        containerColor = StudioSurface,
                        contentColor = StudioTextPrimary
                    ) {
                        NavigationRailItem(
                            selected = currentTab == StudioTab.CREATE,
                            onClick = { currentTab = StudioTab.CREATE },
                            modifier = Modifier.testTag("nav_studio"),
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == StudioTab.CREATE) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome,
                                    contentDescription = stringResource(R.string.nav_studio)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = AmberGold,
                                selectedTextColor = AmberGold,
                                indicatorColor = StudioSurfaceHighest,
                                unselectedIconColor = StudioTextSecondary,
                                unselectedTextColor = StudioTextSecondary
                            )
                        )
                        NavigationRailItem(
                            selected = currentTab == StudioTab.LIBRARY,
                            onClick = { currentTab = StudioTab.LIBRARY },
                            modifier = Modifier.testTag("nav_library"),
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == StudioTab.LIBRARY) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary,
                                    contentDescription = stringResource(R.string.nav_library)
                                )
                            },
                            label = { Text("${stringResource(R.string.nav_library)} (${libraryVideos.size})") },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = AmberGold,
                                selectedTextColor = AmberGold,
                                indicatorColor = StudioSurfaceHighest,
                                unselectedIconColor = StudioTextSecondary,
                                unselectedTextColor = StudioTextSecondary
                            )
                        )
                    }
                }

                val playerProject = activePlayerProject
                if (playerProject != null) {
                    VideoPlayerPublishScreen(
                        project = playerProject,
                        onExportCopy = viewModel::exportCopyToDocumentUri,
                        onBack = viewModel::closePlayer,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    when (currentTab) {
                        StudioTab.CREATE -> CreateStudioScreen(
                            selectedImageUri = selectedImageUri,
                            promptText = promptText,
                            selectedDuration = selectedDuration,
                            selectedAspectRatio = selectedAspectRatio,
                            selectedQuality = selectedQuality,
                            enableAiScenes = enableAiScenes,
                            enableVoiceover = enableVoiceover,
                            productionState = productionState,
                            onImageSelected = viewModel::onImageSelected,
                            onPromptChanged = viewModel::onPromptChanged,
                            onDurationSelected = viewModel::onDurationSelected,
                            onAspectRatioSelected = viewModel::onAspectRatioSelected,
                            onQualitySelected = viewModel::onQualitySelected,
                            onToggleAiScenes = viewModel::onToggleAiScenes,
                            onToggleVoiceover = viewModel::onToggleVoiceover,
                            onGenerateClicked = { viewModel.startProduction(forceDisableAiScenes = false) },
                            onRetryWithoutAiScenes = { viewModel.startProduction(forceDisableAiScenes = true) },
                            onCancelRender = viewModel::cancelProduction,
                            onDismissError = viewModel::dismissError,
                            modifier = Modifier.fillMaxSize()
                        )
                        StudioTab.LIBRARY -> VideoLibraryScreen(
                            videos = libraryVideos,
                            onPlayVideo = viewModel::openPlayer,
                            onDeleteVideo = viewModel::deleteProject,
                            onGoToStudio = { currentTab = StudioTab.CREATE },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
