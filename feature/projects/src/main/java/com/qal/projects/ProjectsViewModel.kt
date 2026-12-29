package com.qal.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qal.data.ProjectRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The Projects place.
 *
 * The list is a Room flow, so a project created by the import screen appears here
 * without a refresh, and a failed import shows up with its reason instead of
 * silently disappearing.
 */
@HiltViewModel
class ProjectsViewModel @Inject constructor(
    private val repository: ProjectRepository,
) : ViewModel() {

    val uiState: StateFlow<ProjectsUiState> = repository.observeProjects()
        .map { projects -> ProjectsUiState(projects = projects) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ProjectsUiState(isLoading = true),
        )

    fun deleteProject(id: String) {
        viewModelScope.launch { repository.deleteProject(id) }
    }
}
