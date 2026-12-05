package io.github.sampathkosireddy.homemediaserver.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sampathkosireddy.homemediaserver.AppSettings
import io.github.sampathkosireddy.homemediaserver.AppState
import io.github.sampathkosireddy.homemediaserver.R
import io.github.sampathkosireddy.homemediaserver.server.StreamSession

/** A shared folder as the Folders tab shows it. [name] is null if the folder is gone. */
data class FolderUi(val key: String, val name: String?, val location: String?)

data class UiState(
    val status: AppState.Status,
    val deviceName: String,
    val folders: List<FolderUi>,
    val version: String,
)

class UiActions(
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRemoveFolder: (String) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenSource: () -> Unit = {},
)

enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    SHARE("Share", R.drawable.ic_cast),
    FOLDERS("Folders", R.drawable.ic_folder),
    SETTINGS("Settings", R.drawable.ic_settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppContent(state: UiState, actions: UiActions, initialTab: Tab = Tab.SHARE) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    if (tab == Tab.SHARE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Home Media Server", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Text(if (tab == Tab.FOLDERS) "Shared folders" else "Settings", fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.FOLDERS && state.folders.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = actions.onAddFolder,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Add folder") },
                )
            }
        },
    ) { padding ->
        Crossfade(targetState = tab, label = "tab") { current ->
            when (current) {
                Tab.SHARE -> ShareTab(state, actions, padding, onAddFolders = { tab = Tab.FOLDERS })
                Tab.FOLDERS -> FoldersTab(state.folders, actions, padding)
                Tab.SETTINGS -> SettingsTab(state, actions, padding)
            }
        }
    }
}

// -- Share tab -------------------------------------------------------------

@Composable
private fun ShareTab(state: UiState, actions: UiActions, padding: PaddingValues, onAddFolders: () -> Unit) {
    val status = state.status
    val noFolders = state.folders.isEmpty()
    val waitingForWifi = status.running && status.address == null
    val visible = status.running && !waitingForWifi
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(padding)
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        ShareButton(
            sharing = status.running,
            warning = waitingForWifi,
            onClick = if (status.running) actions.onStop else actions.onStart,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            when {
                !status.running -> "Not sharing"
                waitingForWifi -> "Waiting for Wi-Fi"
                else -> "Sharing"
            },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                !status.running -> "Tap the button so your TV can see this phone's folders."
                waitingForWifi -> "Connect this phone to the same Wi-Fi as your TV."
                else -> "Your TV can find this phone as “${state.deviceName}”."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (visible && status.address != null) {
            Spacer(Modifier.height(14.dp))
            AddressChip(status.address)
        }
        val problem = when {
            noFolders -> "Add a folder so your TV has something to show."
            !status.running -> status.error  // e.g. sharing couldn't start
            else -> null
        }
        if (problem != null) {
            Spacer(Modifier.height(20.dp))
            WarningBanner(problem, actionLabel = if (noFolders) "Add folder" else null, onAction = onAddFolders)
        }
        Spacer(Modifier.height(28.dp))
        SectionLabel("Now playing", Modifier.fillMaxWidth())
        NowPlaying(status.streams, state.deviceName, sharing = status.running, visible = visible)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ShareButton(
    sharing: Boolean,
    warning: Boolean,
    onClick: () -> Unit,
    // Golden yellow with dark brown text while waiting for Wi-Fi: needs attention, but isn't an error.
    warningFill: Color = Color(0xFFF2B33D),
    warningContent: Color = Color(0xFF3D2600),
) {
    val scheme = MaterialTheme.colorScheme
    // The brand blue in both light and dark mode, so white stays readable on it.
    val fill by animateColorAsState(
        when {
            !sharing -> scheme.primaryContainer
            warning -> warningFill
            else -> Color(0xFF2563EB)
        },
        label = "fill",
    )
    val content = when {
        !sharing -> scheme.primary
        warning -> warningContent
        else -> Color.White
    }
    Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
        if (sharing) PulseRings(fill)
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = fill,
            shadowElevation = if (sharing) 8.dp else 0.dp,
            modifier = Modifier
                .size(168.dp)
                .semantics { contentDescription = if (sharing) "Stop sharing" else "Start sharing" },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(
                    painterResource(if (sharing) R.drawable.ic_cast else R.drawable.ic_power),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(if (sharing) "Tap to stop" else "Tap to share", style = MaterialTheme.typography.labelLarge, color = content)
            }
        }
    }
}

/** Soft rings spreading out from the share button while sharing. */
@Composable
private fun PulseRings(color: Color) {
    val transition = rememberInfiniteTransition(label = "pulse")
    repeat(2) { i ->
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = LinearEasing),
                initialStartOffset = StartOffset(i * 1300),
            ),
            label = "ring$i",
        )
        Box(
            Modifier
                .size(168.dp)
                .graphicsLayer {
                    val scale = 1f + 0.38f * p
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - p) * 0.3f
                }
                .background(color, CircleShape)
        )
    }
}

@Composable
private fun AddressChip(address: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_wifi), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(address, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun WarningBanner(text: String, actionLabel: String?, onAction: () -> Unit) {
    val status = LocalStatusColors.current
    Surface(shape = RoundedCornerShape(16.dp), color = status.warnContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_warning), null, Modifier.size(20.dp), tint = status.warn)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = status.onWarnContainer, modifier = Modifier.weight(1f))
            if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel, color = status.onWarnContainer) }
        }
    }
}

@Composable
private fun NowPlaying(streams: List<StreamSession>, deviceName: String, sharing: Boolean, visible: Boolean) {
    Group {
        if (streams.isEmpty()) {
            ListItem(
                leadingContent = { IconTile(R.drawable.ic_tv) },
                headlineContent = { Text("Nothing playing", fontWeight = FontWeight.Medium) },
                supportingContent = {
                    Text(
                        when {
                            visible -> "On your TV, open VLC, Nova or Kodi and look for “$deviceName” under UPnP or Local network."
                            sharing -> "Once this phone is on Wi-Fi, open VLC, Nova or Kodi on your TV."
                            else -> "Start sharing, then open VLC, Nova or Kodi on your TV."
                        },
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
        streams.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            StreamRow(s)
        }
    }
}

@Composable
private fun StreamRow(s: StreamSession) {
    val status = LocalStatusColors.current
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(R.drawable.ic_movie, container = status.goodContainer, tint = status.good)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(s.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(s.player, s.clientIp, if (s.active) null else "Paused").joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            s.percent?.let {
                Spacer(Modifier.width(12.dp))
                Text("$it%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        s.percent?.let {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { it / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (s.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

// -- Folders tab -----------------------------------------------------------

@Composable
private fun FoldersTab(folders: List<FolderUi>, actions: UiActions, padding: PaddingValues) {
    var removing by remember { mutableStateOf<FolderUi?>(null) }
    if (folders.isEmpty()) {
        EmptyFolders(actions.onAddFolder, padding)
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            Text(
                "Your TV sees these folders and everything inside them.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 16.dp),
            )
            Group {
                folders.forEachIndexed { i, f ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 76.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    val missing = f.name == null
                    ListItem(
                        leadingContent = {
                            IconTile(
                                R.drawable.ic_folder,
                                container = if (missing) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                tint = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = {
                            Text(f.name ?: "Folder unavailable", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            if (missing) {
                                Text("It was moved or access was removed. Remove it and add it again.", color = MaterialTheme.colorScheme.error)
                            } else {
                                Text(f.location ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        trailingContent = {
                            IconButton(onClick = { removing = f }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove ${f.name ?: "folder"}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
            Spacer(Modifier.height(96.dp))  // room for the Add folder button
        }
    }
    removing?.let { f ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop sharing “${f.name ?: "this folder"}”?") },
            text = { Text("Your TV won't see this folder any more. Nothing is deleted from your phone.") },
            confirmButton = { TextButton(onClick = { actions.onRemoveFolder(f.key); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyFolders(onAdd: () -> Unit, padding: PaddingValues) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(96.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(24.dp))
        Text("No folders yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add the folder that holds your movies, such as Movies, or a folder inside Download.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAdd, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add folder")
        }
    }
}

// -- Settings tab ----------------------------------------------------------

@Composable
private fun SettingsTab(state: UiState, actions: UiActions, padding: PaddingValues) {
    var renaming by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(padding)
            .padding(horizontal = 20.dp),
    ) {
        SectionLabel("On your TV")
        Group {
            SettingRow(R.drawable.ic_tv, "Name on your TV", state.deviceName, trailing = R.drawable.ic_edit) { renaming = true }
        }
        SectionLabel("Reliability")
        Group {
            SettingRow(
                R.drawable.ic_battery,
                "Battery & background",
                "Set battery saver to “No restrictions” so sharing keeps going with the screen off.",
                trailing = R.drawable.ic_chevron_right,
                onClick = actions.onOpenAppSettings,
            )
        }
        SectionLabel("About")
        Group {
            SettingRow(R.drawable.ic_info, "Version", state.version)
            HorizontalDivider(Modifier.padding(start = 76.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SettingRow(
                R.drawable.ic_code,
                "Source code",
                "github.com/sampathkosireddy/home-media-server",
                trailing = R.drawable.ic_chevron_right,
                onClick = actions.onOpenSource,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
    if (renaming) RenameDialog(state.deviceName, onDismiss = { renaming = false }, onSave = { actions.onRename(it); renaming = false })
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val trimmed = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name on your TV") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= AppSettings.MAX_NAME_LENGTH) name = it },
                singleLine = true,
                supportingText = { Text("Shown in your TV player's list of servers") },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(trimmed) }, enabled = trimmed.isNotEmpty() && trimmed != current) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SettingRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    @DrawableRes trailing: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    val content = @Composable {
        ListItem(
            leadingContent = { IconTile(icon) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
            supportingContent = { Text(subtitle) },
            trailingContent = trailing?.let { { Icon(painterResource(it), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
    if (onClick == null) content() else Surface(onClick = onClick, color = Color.Transparent) { content() }
}

// -- shared pieces -----------------------------------------------------------

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp),
    )
}

/** A rounded group of rows, like Android's own Settings. */
@Composable
private fun Group(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun IconTile(
    @DrawableRes icon: Int,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(Modifier.size(44.dp).background(container, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

// -- previews (rendered on the PC with sample data) ---------------------------

private val sampleFolders = listOf(
    FolderUi("a", "Movies", "Phone storage"),
    FolderUi("b", "Camera", "Phone storage › DCIM"),
    FolderUi("c", "Series", "SD card"),
)
private val sampleStreams = listOf(
    StreamSession("192.168.1.34", "Nova", "Salaar Part 1 – Ceasefire (2023).mkv", 62, active = true),
    StreamSession("192.168.1.40", "VLC", "VID_20261125_220122.mp4", 18, active = false),
)
private val sharing = AppState.Status(running = true, address = "192.168.1.26:8200", streams = sampleStreams)

@Composable
private fun Sample(dark: Boolean, status: AppState.Status, folders: List<FolderUi> = sampleFolders, tab: Tab = Tab.SHARE) {
    AppTheme(darkTheme = dark) { AppContent(UiState(status, "Xiaomi 17", folders, "0.1.0"), UiActions(), tab) }
}

@Preview(name = "1 Share off", widthDp = 412, heightDp = 892)
@Composable private fun PreviewShareOff() = Sample(false, AppState.Status())

@Preview(name = "2 Share on", widthDp = 412, heightDp = 892)
@Composable private fun PreviewShareOn() = Sample(false, sharing)

@Preview(name = "3 Share on dark", widthDp = 412, heightDp = 892)
@Composable private fun PreviewShareOnDark() = Sample(true, sharing)

@Preview(name = "4 Share no wifi", widthDp = 412, heightDp = 892)
@Composable private fun PreviewShareNoWifi() =
    Sample(false, AppState.Status(running = true, error = "Connect this phone to the same Wi-Fi as your TV."))

@Preview(name = "5 Folders", widthDp = 412, heightDp = 892)
@Composable private fun PreviewFolders() = Sample(false, sharing, tab = Tab.FOLDERS)

@Preview(name = "6 Folders empty", widthDp = 412, heightDp = 892)
@Composable private fun PreviewFoldersEmpty() = Sample(false, AppState.Status(), folders = emptyList(), tab = Tab.FOLDERS)

@Preview(name = "7 Settings", widthDp = 412, heightDp = 892)
@Composable private fun PreviewSettings() = Sample(false, sharing, tab = Tab.SETTINGS)

@Preview(name = "8 Settings dark", widthDp = 412, heightDp = 892)
@Composable private fun PreviewSettingsDark() = Sample(true, sharing, tab = Tab.SETTINGS)

@Preview(name = "9 Share no wifi dark", widthDp = 412, heightDp = 892)
@Composable private fun PreviewShareNoWifiDark() =
    Sample(true, AppState.Status(running = true, error = "Connect this phone to the same Wi-Fi as your TV."))
