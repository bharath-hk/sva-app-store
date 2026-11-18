package com.bharathhk.sva.install

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface InstallStatus {
    data class Downloading(val progress: Float) : InstallStatus
    data object Verifying : InstallStatus
    data object Installing : InstallStatus
    data object WaitingForUser : InstallStatus
    data class Failed(val message: String) : InstallStatus
}

/** In-memory progress of installs, keyed by package name, for the UI. */
object InstallTracker {
    private val _statuses = MutableStateFlow<Map<String, InstallStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, InstallStatus>> = _statuses.asStateFlow()

    /** Bumped whenever an install finishes, so the UI re-reads installed versions. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun set(packageName: String, status: InstallStatus?) {
        _statuses.update { if (status == null) it - packageName else it + (packageName to status) }
    }

    fun packagesChanged() {
        _changes.update { it + 1 }
    }
}
