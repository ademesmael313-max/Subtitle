@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package com.qal.projects

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.qal.design.theme.QalTheme
import com.qal.model.Project
import com.qal.model.SampleData

/** UI state for the Projects place. */
data class ProjectsUiState(
    val projects: List<Project> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
) {
    val isEmpty: Boolean get() = !isLoading && errorMessage == null && projects.isEmpty()
}

/**
 * Projects place.
 *
 * Each card shares its bounds with the editor and its thumbnail with the video
 * surface, so opening a project is a container transform rather than a cut.
 */
@Composable
fun ProjectsScreen(
    state: ProjectsUiState,
    onOpenProject: (String) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Projects", style = type.titleLarge, color = colors.onBackground)
                        Text(
                            "Short clips, captioned in minutes",
                            style = type.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.onBackground,
                ),
            )
        },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))
            state.errorMessage != null -> MessageState(
                message = state.errorMessage!!,
                modifier = Modifier.padding(padding),
            )
            state.isEmpty -> EmptyState(Modifier.padding(padding))
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(
                    start = spacing.lg,
                    end = spacing.lg,
                    top = spacing.sm,
                    bottom = spacing.xxl,
                ),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.lg),
            ) {
                items(state.projects, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        onClick = { onOpenProject(project.id) },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: Project,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    with(sharedTransitionScope) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shapes.card)
                .background(colors.surface)
                .sharedBounds(
                    rememberSharedContentState(
                        key = "project-${project.id}-bounds",
                        animatedVisibilityScope = animatedVisibilityScope,
                    ),
                    animatedVisibilityScope = animatedVisibilityScope,
                    resizeMode = ResizeMode.scaleToBounds(
                        keepAspectRatio = false,
                        snapping = false,
                    ),
                )
                .padding(spacing.sm)
                .clickable(onClick = onClick),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 16f)
                    .clip(shapes.thumbnail)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.hsv(project.accentHue, 0.55f, 0.62f),
                                Color.hsv(project.accentHue, 0.72f, 0.28f),
                            ),
                        ),
                    )
                    .sharedElement(
                        rememberSharedContentState(
                            key = "project-${project.id}-thumb",
                            animatedVisibilityScope = animatedVisibilityScope,
                        ),
                        animatedVisibilityScope = animatedVisibilityScope,
                    ),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    text = project.durationLabel,
                    style = type.caption,
                    color = Color.White,
                    modifier = Modifier.padding(spacing.sm),
                )
            }

            Column(modifier = Modifier.padding(spacing.sm)) {
                Text(
                    text = project.title,
                    style = type.titleMedium,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${project.language.englishName} · ${project.captionCount} captions",
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Loading projects…", style = QalTheme.type.bodyMedium, color = QalTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun MessageState(message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, style = QalTheme.type.bodyMedium, color = QalTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    val colors = QalTheme.colors
    val type = QalTheme.type
    val spacing = QalTheme.spacing
    val shapes = QalTheme.shapes

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(color = colors.surface, shape = shapes.card, modifier = Modifier.padding(spacing.xl)) {
            Column(
                modifier = Modifier.padding(spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = colors.accent)
                Text(
                    "No clips yet",
                    style = type.titleMedium,
                    color = colors.onSurface,
                    modifier = Modifier.padding(top = spacing.sm),
                )
                Text(
                    "Tap Create to import a clip from your gallery.",
                    style = type.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(name = "Projects — light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun ProjectsLightPreview() {
    QalTheme(darkTheme = false) {
        PreviewHost { animated ->
            ProjectsScreen(
                state = ProjectsUiState(projects = SampleData.projects),
                onOpenProject = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

@Preview(name = "Projects — dark", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun ProjectsDarkPreview() {
    QalTheme(darkTheme = true) {
        PreviewHost { animated ->
            ProjectsScreen(
                state = ProjectsUiState(projects = SampleData.projects),
                onOpenProject = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

@Preview(name = "Projects — empty", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun ProjectsEmptyPreview() {
    QalTheme(darkTheme = true) {
        PreviewHost { animated ->
            ProjectsScreen(
                state = ProjectsUiState(),
                onOpenProject = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

/**
 * Previews have no NavHost, so they provide the two scopes the screen needs:
 * the shared-transition layout and the animated-content scope.
 */
@Composable
private fun PreviewHost(content: @Composable SharedTransitionScope.(AnimatedVisibilityScope) -> Unit) {
    SharedTransitionLayout {
        AnimatedContent(targetState = true, label = "preview") { _ ->
            content(this@SharedTransitionLayout, this@AnimatedContent)
        }
    }
}
