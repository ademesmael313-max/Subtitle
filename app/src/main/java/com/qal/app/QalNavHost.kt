@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package com.qal.app

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import androidx.navigation.toRoute
import com.qal.design.theme.QalTheme
import com.qal.editor.EditorScreen
import com.qal.editor.EditorViewModel
import com.qal.export.ExportViewModel
import com.qal.imports.ImportScreen
import com.qal.imports.ImportViewModel
import com.qal.model.LanguageTag
import com.qal.projects.ProjectsScreen
import com.qal.projects.ProjectsViewModel
import kotlinx.serialization.Serializable

// --- Type-safe routes -------------------------------------------------------

@Serializable
data object RouteProjects

@Serializable
data object RouteCreate

@Serializable
data object RouteMe

@Serializable
data class RouteEditor(val projectId: String)

@Serializable
data class RouteExport(val projectId: String)

data class RouteTranscribe(val projectId: String, val sourceUri: String)

// --- App shell --------------------------------------------------------------

@Composable
fun QalApp(
    sharedClipReceived: Boolean = false,
    onSharedClipConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // A clip shared into Qal opens the import screen, once.
    LaunchedEffect(sharedClipReceived) {
        if (sharedClipReceived) {
            onSharedClipConsumed()
            navController.navigate(RouteCreate)
        }
    }

    val showBottomBar = currentRoute == RouteProjects::class.qualifiedName ||
        currentRoute == RouteCreate::class.qualifiedName ||
        currentRoute == RouteMe::class.qualifiedName

    val barOffset by animateFloatAsState(
        targetValue = if (showBottomBar) 0f else 1f,
        animationSpec = QalTheme.motion.standard(240),
        label = "bottom-bar-offset",
    )

    SharedTransitionLayout {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = RouteProjects,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable<RouteProjects> {
                    val viewModel: ProjectsViewModel = hiltViewModel()
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    ProjectsScreen(
                        state = state,
                        onOpenProject = { id -> navController.navigate(RouteEditor(projectId = id)) },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                    )
                }

                composable<RouteCreate> {
                    val viewModel: ImportViewModel = hiltViewModel()
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    var language by androidx.compose.runtime.rememberSaveable {
                        androidx.compose.runtime.mutableStateOf(LanguageTag.ENGLISH)
                    }
                    ImportScreen(
                        state = state,
                        language = language,
                        onLanguageChange = { language = it },
                        onClipPicked = { uri -> viewModel.importFromPicker(uri, language) },
                        onOpenProject = { id -> navController.navigate(RouteEditor(projectId = id)) },
                        onRetry = { viewModel.reset() },
                        onDismiss = { navController.popBackStack() },
                    )
                }

                composable<RouteMe> {
                    MeScreen(
                        onLeftHandedChange = {},
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<RouteEditor>(
                    deepLinks = listOf(navDeepLink<RouteEditor>(basePath = "qal://project/{projectId}")),
                ) { entry ->
                    val route = entry.toRoute<RouteEditor>()
                    val viewModel: EditorViewModel = hiltViewModel()
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    EditorScreen(
                        state = state,
                        player = viewModel.playerController,
                        onEvent = viewModel::onEvent,
                        onBack = { navController.popBackStack() },
                        onExport = { navController.navigate(RouteExport(projectId = route.projectId)) },
                        onTranscribe = {
                            val uri = state.project.sourceUri ?: state.project.sourcePath
                            if (uri != null) {
                                navController.navigate(RouteTranscribe(route.projectId, uri))
                            }
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                    )
                }

                composable<RouteTranscribe>(
                    // Deep link: qal://transcribe/<projectId>?sourceUri=<uri>
                    deepLinks = listOf(
                        navDeepLink<RouteTranscribe>(
                            basePath = "qal://transcribe/{projectId}?sourceUri={sourceUri}",
                        )
                    ),
                ) { entry ->
                    val route = entry.toRoute<RouteTranscribe>()
                    com.qal.transcribe.TranscriptionScreen(
                        projectId = route.projectId,
                        sourceUri = route.sourceUri,
                        onDone = { navController.popBackStack() },
                        // The low-credit sheet's "Get credits" action lands on the
                        // tab that already hosts the balance card and top-up sheet,
                        // rather than opening a second, parallel billing flow.
                        onOpenBilling = { navController.navigate(RouteMe) },
                    )
                }

                composable<RouteExport>(
                    // Deep link: qal://export/<projectId> opens the export screen
                    // for that project straight from a notification or a link.
                    deepLinks = listOf(navDeepLink<RouteExport>(basePath = "qal://export/{projectId}")),
                ) { entry ->
                    val route = entry.toRoute<RouteExport>()
                    val viewModel: ExportViewModel = hiltViewModel()
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val context = LocalContext.current
                    val project = state.project
                    if (project != null) {
                        com.qal.export.ExportScreen(
                            state = state,
                            project = project,
                            frame = state.frame,
                            language = state.language,
                            onStart = { style, exportFrame, language ->
                                viewModel.start(style, exportFrame, language)
                            },
                            onToggleSrt = viewModel::setIncludeSrt,
                            onToggleVtt = viewModel::setIncludeVtt,
                            onCancel = viewModel::cancel,
                            onOpen = { path -> openInGallery(context, path) },
                            onShare = { path -> shareVideo(context, path) },
                            onBack = { navController.popBackStack() },
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            androidx.compose.material3.Text("Loading project…", color = QalTheme.colors.onSurfaceVariant)
                        }
                    }
                }
            }

            QalBottomBar(
                selected = when {
                    currentRoute == RouteProjects::class.qualifiedName -> QalTab.PROJECTS
                    currentRoute == RouteCreate::class.qualifiedName -> QalTab.CREATE
                    currentRoute == RouteMe::class.qualifiedName -> QalTab.ME
                    else -> null
                },
                onTabSelected = { tab ->
                    val destination = when (tab) {
                        QalTab.PROJECTS -> RouteProjects
                        QalTab.CREATE -> RouteCreate
                        QalTab.ME -> RouteMe
                    }
                    navController.navigate(destination) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .graphicsLayer {
                        translationY = barOffset * 160f
                        alpha = 1f - barOffset
                    },
            )
        }
    }
}

/** Opens an exported video in the system gallery player. */
private fun openInGallery(context: android.content.Context, path: String) {
    val uri = android.net.Uri.parse(path)
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/*")
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}

/** Shares an exported video with another app. */
private fun shareVideo(context: android.content.Context, path: String) {
    val uri = android.net.Uri.parse(path)
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "video/*"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(android.content.Intent.createChooser(intent, "Share video"))
    }
}
