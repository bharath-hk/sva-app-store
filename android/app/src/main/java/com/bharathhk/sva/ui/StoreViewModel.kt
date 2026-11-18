package com.bharathhk.sva.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bharathhk.sva.data.Catalog
import com.bharathhk.sva.data.CatalogApp
import com.bharathhk.sva.data.CatalogRepository
import com.bharathhk.sva.data.InstalledApps
import com.bharathhk.sva.data.InstalledInfo
import com.bharathhk.sva.install.InstallStatus
import com.bharathhk.sva.install.InstallTracker
import com.bharathhk.sva.install.UpdateEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppRow(
    val app: CatalogApp,
    val installed: InstalledInfo?,
    val status: InstallStatus?,
    val compatible: Boolean,
    val isStore: Boolean,
) {
    val hasUpdate: Boolean get() = installed != null && app.versionCode > installed.versionCode
    val busy: Boolean
        get() = status != null && status !is InstallStatus.Failed
}

data class StoreUiState(
    val rows: List<AppRow> = emptyList(),
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val canInstall: Boolean = true,
    val storeName: String = "",
) {
    val updatable: List<AppRow> get() = rows.filter { it.hasUpdate && it.compatible && !it.busy }
}

class StoreViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()

    private val catalog = MutableStateFlow<Catalog?>(CatalogRepository.cached(application))
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    private val resumeTick = MutableStateFlow(0)
    private val loadState = combine(refreshing, error) { busy, err -> busy to err }

    val state: StateFlow<StoreUiState> = combine(
        catalog, InstallTracker.statuses, InstallTracker.changes, resumeTick, loadState,
    ) { cat, statuses, _, _, (busy, err) ->
        val rows = cat?.apps.orEmpty()
            .map { app ->
                AppRow(
                    app = app,
                    installed = InstalledApps.get(context, app.packageName),
                    status = statuses[app.packageName],
                    compatible = Build.VERSION.SDK_INT >= app.minSdk,
                    isStore = app.packageName == context.packageName,
                )
            }
            // Updates first; otherwise keep the catalog's order (sortedBy is stable).
            .sortedBy { if (it.hasUpdate) 0 else 1 }
        StoreUiState(
            rows = rows,
            loaded = cat != null,
            refreshing = busy,
            error = err,
            canInstall = context.packageManager.canRequestPackageInstalls(),
            storeName = cat?.storeName.orEmpty(),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StoreUiState(refreshing = true))

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                catalog.value = CatalogRepository.fetch(context)
                error.value = null
            } catch (e: Exception) {
                error.value = "Couldn't reach the store (${e.message ?: e.javaClass.simpleName}). " +
                    if (catalog.value != null) "Showing the last list." else "Check your connection."
            } finally {
                refreshing.value = false
            }
        }
    }

    /** Re-read installed versions, e.g. after the tester uninstalled something. */
    fun onResume() = resumeTick.update { it + 1 }

    fun install(app: CatalogApp) {
        viewModelScope.launch {
            runCatching { UpdateEngine.install(context, app, background = false) }
        }
    }

    fun updateAll() {
        // The store goes last: updating it restarts the app.
        val apps = state.value.updatable.sortedBy { it.isStore }.map { it.app }
        viewModelScope.launch {
            for (app in apps) runCatching { UpdateEngine.install(context, app, background = false) }
        }
    }

    fun open(packageName: String) {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun dismissStatus(packageName: String) = InstallTracker.set(packageName, null)
}
