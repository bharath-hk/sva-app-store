package com.bharathhk.sva.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.bharathhk.sva.R
import com.bharathhk.sva.data.StoreSettings
import com.bharathhk.sva.install.InstallStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoreScreen(viewModel: StoreViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var autoUpdate by remember { mutableStateOf(StoreSettings.autoUpdate(context)) }
    var wifiOnly by remember { mutableStateOf(StoreSettings.wifiOnly(context)) }
    val updateCount = state.updatable.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.storeName.ifBlank { stringResource(R.string.app_name) }) },
                actions = {
                    IconButton(onClick = viewModel::refresh, enabled = !state.refreshing) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Settings")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Update apps automatically") },
                                trailingIcon = { Checkbox(checked = autoUpdate, onCheckedChange = null) },
                                onClick = {
                                    autoUpdate = !autoUpdate
                                    StoreSettings.setAutoUpdate(context, autoUpdate)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Only on Wi-Fi") },
                                trailingIcon = { Checkbox(checked = wifiOnly, onCheckedChange = null) },
                                onClick = {
                                    wifiOnly = !wifiOnly
                                    StoreSettings.setWifiOnly(context, wifiOnly)
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (updateCount > 1 && state.canInstall) {
                ExtendedFloatingActionButton(onClick = viewModel::updateAll) {
                    Text("Update all ($updateCount)")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!state.canInstall) {
                PermissionBanner {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }
            }
            state.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (state.loaded && state.rows.isEmpty()) {
                Text("No apps yet.", Modifier.padding(16.dp))
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.rows, key = { it.app.packageName }) { row ->
                    AppCard(
                        row = row,
                        canInstall = state.canInstall,
                        onInstall = { viewModel.install(row.app) },
                        onOpen = { viewModel.open(row.app.packageName) },
                        onDismiss = { viewModel.dismissStatus(row.app.packageName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionBanner(onAllow: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("One-time setup", style = MaterialTheme.typography.titleSmall)
            Text(
                "Allow this store to install apps. After that, updates arrive on their own.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Button(onClick = onAllow) { Text("Allow") }
        }
    }
}

@Composable
private fun AppCard(
    row: AppRow,
    canInstall: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    var expanded by rememberSaveable(row.app.packageName) { mutableStateOf(false) }
    ElevatedCard(
        Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(name = row.app.name, url = row.app.iconUrl)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        row.app.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        versionLine(row),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                ActionArea(row, canInstall, onInstall, onOpen)
            }
            StatusLine(row, onDismiss)
            if (row.installed != null && !row.installed.installedByStore && !row.isStore) {
                Text(
                    "Installed from elsewhere, so updates will ask you to confirm. " +
                        "Uninstall it and install it from here once to get automatic updates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (row.app.summary.isNotBlank()) {
                Text(
                    row.app.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            AnimatedVisibility(visible = expanded && row.app.changelog.isNotBlank()) {
                Column(Modifier.padding(top = 8.dp)) {
                    Text("What's new", style = MaterialTheme.typography.labelLarge)
                    Text(row.app.changelog, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AppIcon(name: String, url: String?) {
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun versionLine(row: AppRow): String {
    val context = LocalContext.current
    val size = if (row.app.sizeBytes > 0) " · " + Formatter.formatShortFileSize(context, row.app.sizeBytes) else ""
    val installed = row.installed
    return when {
        installed == null -> "${row.app.versionName}$size"
        row.hasUpdate -> "${installed.versionName} → ${row.app.versionName}$size"
        else -> "${installed.versionName ?: row.app.versionName} · up to date"
    }
}

@Composable
private fun ActionArea(row: AppRow, canInstall: Boolean, onInstall: () -> Unit, onOpen: () -> Unit) {
    val status = row.status
    when {
        !row.compatible -> Text(
            "Needs a newer Android",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        status is InstallStatus.Downloading -> CircularProgressIndicator(
            progress = { status.progress },
            modifier = Modifier.size(32.dp),
        )
        row.busy -> CircularProgressIndicator(Modifier.size(32.dp))
        row.installed == null -> Button(onClick = onInstall, enabled = canInstall) { Text("Install") }
        row.hasUpdate -> Button(onClick = onInstall, enabled = canInstall) { Text("Update") }
        row.isStore -> Unit
        else -> OutlinedButton(onClick = onOpen) { Text("Open") }
    }
}

@Composable
private fun StatusLine(row: AppRow, onDismiss: () -> Unit) {
    val text = when (val status = row.status) {
        is InstallStatus.Downloading -> "Downloading ${(status.progress * 100).toInt()}%"
        InstallStatus.Verifying -> "Checking the download…"
        InstallStatus.Installing -> "Installing…"
        InstallStatus.WaitingForUser -> "Waiting for you to confirm"
        is InstallStatus.Failed -> null
        null -> null
    }
    if (text != null) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    val failed = row.status as? InstallStatus.Failed ?: return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Text(
            failed.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDismiss) { Text("OK") }
    }
}
