@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package com.qal.app

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import androidx.navigation.toRoute
import com.qal.design.theme.QalTheme
import com.qal.editor.EditorScreen
import com.qal.editor.EditorStateHolder
import com.qal.editor.sampleEditorState
import com.qal.model.SampleData
import com.qal.projects.ProjectsScreen
import com.qal.projects.ProjectsUiState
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
data class RouteExport(val exportId: String)

// --- App shell --------------------------------------------------------------

@Composable
fun QalApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = currentRoute == RouteProjects::class.qualifiedName ||
        currentRoute == RouteCreate::class.qualifiedName ||
        currentRoute == RouteMe::class.qualifiedName

    // The bar slides away when the editor opens; it never just disappears.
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
                    ProjectsScreen(
                        state = ProjectsUiState(projects = SampleData.projects),
                        onOpenProject = { id ->
                            navController.navigate(RouteEditor(projectId = id))
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                    )
                }

                composable<RouteCreate> {
                    CreateMorphSheet(onDismiss = { navController.popBackStack() })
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
                    val holder = remember(route.projectId) {
                        EditorStateHolder(
                            sampleEditorState().copy(project = SampleData.project(route.projectId)),
                        )
                    }
                    EditorScreen(
                        state = holder.state,
                        onBack = { navController.popBackStack() },
                        onToolSelected = { tool -> holder.openTool(tool) },
                        onCloseSheet = { holder.closeSheet() },
                        onSheetDrag = { fraction -> holder.dragSheet(fraction) },
                        onSheetSettle = { holder.settleSheet() },
                        onSelectCaption = { id -> holder.selectCaption(id) },
                        onToggleLeftHanded = { holder.toggleLeftHanded() },
                        onCaptionTextChange = { text ->
                            holder.state.activeCaptionId?.let { activeId ->
                                holder.updateCaptionText(activeId, text)
                            }
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                    )
                }

                composable<RouteExport>(
                    deepLinks = listOf(navDeepLink<RouteExport>(basePath = "qal://export/{exportId}")),
                ) { entry ->
                    val route = entry.toRoute<RouteExport>()
                    ExportScreen(
                        exportId = route.exportId,
                        onBack = { navController.popBackStack() },
                    )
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
