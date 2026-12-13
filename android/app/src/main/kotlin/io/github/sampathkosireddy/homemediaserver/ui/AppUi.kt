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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sampathkosireddy.homemediaserver.AppIcon
import io.github.sampathkosireddy.homemediaserver.AppRelease
import io.github.sampathkosireddy.homemediaserver.AppSettings
import io.github.sampathkosireddy.homemediaserver.AppState
import io.github.sampathkosireddy.homemediaserver.R
import io.github.sampathkosireddy.homemediaserver.VideoAccess
import io.github.sampathkosireddy.homemediaserver.server.StreamSession
import io.github.sampathkosireddy.homemediaserver.server.IdleTimer
import kotlinx.coroutines.launch

/**
 * A shared folder as the Folders tab shows it. [name] is null if the folder
 * is gone. The Download folder ([isDownloads]) depends on [videoAccess].
 */
data class FolderUi(
    val key: String,
    val name: String?,
    val location: String?,
    val isDownloads: Boolean = false,
    val videoAccess: VideoAccess = VideoAccess.ALL,
)

data class UiState(
    val status: AppState.Status,
    val deviceName: String,
    val folders: List<FolderUi>,
    val version: String,
    val update: UpdateUi = UpdateUi(),
    /** Minutes with nothing played before sharing turns off; 0 means never. */
    val idleMinutes: Int = IdleTimer.DEFAULT_MINUTES,
    /** When sharing turns off unless something plays, as a time ("11:30 pm"). */
    val stopsAt: String? = null,
    /** Which home-screen icon is on. */
    val appIcon: AppIcon = AppIcon.MATCH_THEME,
)

/** What the update check knows. [available] is set only when it's newer than the installed version. */
data class UpdateUi(
    val available: AppRelease? = null,
    val upToDate: Boolean = false,
    val checking: Boolean = false,
    val autoCheck: Boolean = true,
)

class UiActions(
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    /** Opens the folder picker. */
    val onAddFolder: () -> Unit = {},
    /** Adds the Download folder, asking for video access first if needed. */
    val onAddDownloads: () -> Unit = {},
    val onFixVideoAccess: () -> Unit = {},
    val onRemoveFolder: (String) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenSource: () -> Unit = {},
    /** Downloads the newer version. */
    val onGetUpdate: () -> Unit = {},
    val onCheckUpdates: () -> Unit = {},
    val onAutoCheckChange: (Boolean) -> Unit = {},
    val onIdleChange: (Int) -> Unit = {},
    val onAppIconChange: (AppIcon) -> Unit = {},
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
    var choosing by rememberSaveable { mutableStateOf(false) }
    // The folder picker can't choose Download, so offer it separately until it's added.
    val startAdding = if (state.folders.any { it.isDownloads }) actions.onAddFolder else ({ choosing = true })
    if (choosing) {
        AddFolderSheet(
            onDownloads = actions.onAddDownloads,
            onChooseFolder = actions.onAddFolder,
            onDismiss = { choosing = false },
        )
    }
    var helping by rememberSaveable { mutableStateOf(false) }
    if (helping) Sheet(onDismiss = { helping = false }) { HowToWatch(state.deviceName) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    if (tab == Tab.SHARE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(32.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("HomeStream", fontWeight = FontWeight.SemiBold)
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
                    onClick = startAdding,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Add folder") },
                )
            }
        },
    ) { padding ->
        Crossfade(targetState = tab, label = "tab") { current ->
            when (current) {
                Tab.SHARE -> ShareTab(state, actions, padding, onAddFolders = { tab = Tab.FOLDERS }, onHowToWatch = { helping = true })
                Tab.FOLDERS -> FoldersTab(state.folders, actions, padding, onAdd = startAdding)
                Tab.SETTINGS -> SettingsTab(state, actions, padding, onHowToWatch = { helping = true })
            }
        }
    }
}

// -- Share tab -------------------------------------------------------------

@Composable
private fun ShareTab(
    state: UiState,
    actions: UiActions,
    padding: PaddingValues,
    onAddFolders: () -> Unit,
    onHowToWatch: () -> Unit,
) {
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
                !status.running -> status.note ?: "Watch this phone's videos on your TV"
                waitingForWifi -> "Join the same Wi-Fi as your TV"
                else -> "Shows on your TV as “${state.deviceName}”"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (visible && status.address != null) {
            Spacer(Modifier.height(14.dp))
            AddressChip(status.address)
            state.stopsAt?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Turns off at $it if nothing plays",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // One short line plus a button that fixes it.
        val problem: Triple<String, String, () -> Unit>? = when {
            noFolders -> Triple("No folders shared yet", "Add", onAddFolders)
            !status.running && status.error != null -> Triple(status.error, "Try again", actions.onStart)
            else -> null
        }
        if (problem != null) {
            Spacer(Modifier.height(20.dp))
            Banner(problem.first, problem.second, problem.third)
        }
        state.update.available?.let {
            Spacer(Modifier.height(if (problem != null) 12.dp else 20.dp))
            Banner("Version ${it.version} is available", "Download", actions.onGetUpdate, info = true)
        }
        // What's playing only matters once the TV can reach the phone.
        if (visible || status.streams.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            SectionLabel("Now playing", Modifier.fillMaxWidth())
            NowPlaying(status.streams)
        }
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onHowToWatch) {
            Icon(painterResource(R.drawable.ic_help), null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("How to watch on your TV")
        }
        Spacer(Modifier.height(16.dp))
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
    // Off is pale mint in light mode, but grey in dark mode, where the dark
    // theme's teal container looks too much like "sharing".
    val dark = scheme.surface.luminance() < 0.5f
    val offFill = if (dark) scheme.surfaceContainerHighest else scheme.primaryContainer
    // Sharing is the icon's teal with its navy on top, in both modes.
    val fill by animateColorAsState(
        when {
            !sharing -> offFill
            warning -> warningFill
            else -> BrandTeal
        },
        label = "fill",
    )
    val content = when {
        !sharing -> scheme.primary
        warning -> warningContent
        else -> BrandNavy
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

/** One short line and the button that deals with it: a warning (amber) or, with [info], news (blue). */
@Composable
private fun Banner(text: String, actionLabel: String, onAction: () -> Unit, info: Boolean = false) {
    val status = LocalStatusColors.current
    val scheme = MaterialTheme.colorScheme
    val container = if (info) scheme.primaryContainer else status.warnContainer
    val content = if (info) scheme.onPrimaryContainer else status.onWarnContainer
    val iconTint = if (info) scheme.onPrimaryContainer else status.warn
    Surface(shape = RoundedCornerShape(16.dp), color = container, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(if (info) R.drawable.ic_update else R.drawable.ic_warning), null, Modifier.size(20.dp), tint = iconTint)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = content, modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onAction) { Text(actionLabel, color = content, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun NowPlaying(streams: List<StreamSession>) {
    Group {
        if (streams.isEmpty()) {
            ListItem(
                leadingContent = { IconTile(R.drawable.ic_tv) },
                headlineContent = { Text("Nothing playing", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("Start a video from your TV", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
private fun FoldersTab(folders: List<FolderUi>, actions: UiActions, padding: PaddingValues, onAdd: () -> Unit) {
    // By key, so the sheet follows the folder as its state changes (e.g. after allowing access).
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    if (folders.isEmpty()) {
        EmptyFolders(onAdd, padding)
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Group {
                folders.forEachIndexed { i, f ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 76.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    FolderRow(f) { openKey = f.key }
                }
            }
            Spacer(Modifier.height(96.dp))  // room for the Add folder button
        }
    }
    folders.firstOrNull { it.key == openKey }?.let { f ->
        val close = { openKey = null }
        Sheet(onDismiss = close) { hide ->
            FolderDetails(
                f,
                onFix = { hide { actions.onFixVideoAccess() } },
                onRemove = { hide { actions.onRemoveFolder(f.key) } },
            )
        }
    }
}

private enum class Tone { OK, WARN, ERROR }

/** What's wrong with a folder: a short line for its row, and the full story for its sheet. */
private data class FolderProblem(val tone: Tone, val short: String, val detail: String, val fix: String?)

private fun FolderUi.problem(): FolderProblem? = when {
    isDownloads && videoAccess == VideoAccess.NONE -> FolderProblem(Tone.ERROR, "No access to videos",
        "Your TV can't see Download until you allow access to your videos.", "Allow access")
    isDownloads && videoAccess == VideoAccess.SELECTED -> FolderProblem(Tone.WARN, "Only videos you picked",
        "Your TV sees only the videos you picked. Allow all videos to share the whole folder.", "Allow all videos")
    name == null -> FolderProblem(Tone.ERROR, "Moved, or access removed",
        "This folder was moved or deleted, or Android took back access to it. Remove it, then add it again.", null)
    else -> null
}

@Composable
private fun toneColors(tone: Tone): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val status = LocalStatusColors.current
    return when (tone) {
        Tone.OK -> scheme.primaryContainer to scheme.primary
        Tone.WARN -> status.warnContainer to status.warn
        Tone.ERROR -> scheme.errorContainer to scheme.error
    }
}

private val FolderUi.icon: Int get() = if (isDownloads) R.drawable.ic_download else R.drawable.ic_folder
private val FolderUi.title: String get() = name ?: "Folder unavailable"

@Composable
private fun FolderRow(f: FolderUi, onClick: () -> Unit) {
    val problem = f.problem()
    val (container, tint) = toneColors(problem?.tone ?: Tone.OK)
    Surface(onClick = onClick, color = Color.Transparent) {
        ListItem(
            leadingContent = { IconTile(f.icon, container, tint) },
            headlineContent = { Text(f.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(problem?.short ?: f.location.orEmpty(), color = if (problem != null) tint else Color.Unspecified,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

/** A folder's sheet: what the TV sees, what's wrong and how to fix it, and Remove. */
@Composable
private fun FolderDetails(f: FolderUi, onFix: () -> Unit, onRemove: () -> Unit) {
    val problem = f.problem()
    val (container, tint) = toneColors(problem?.tone ?: Tone.OK)
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(f.icon, container, tint)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(f.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                f.location?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            problem?.detail ?: if (f.isDownloads) "Your TV sees the videos in Download and the folders inside it."
            else "Your TV sees everything inside this folder.",
            style = MaterialTheme.typography.bodyLarge,
            color = if (problem != null) tint else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(24.dp))
        problem?.fix?.let { label ->
            Button(onClick = onFix, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(label) }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(onClick = onRemove, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("Remove from TV", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Nothing is deleted from your phone",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A bottom sheet that slides away before running an action ([hide]). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable (hide: (then: () -> Unit) -> Unit) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hide: (() -> Unit) -> Unit = { then ->
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss(); then() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        content(hide)
    }
}

/** Steps for finding the phone in a TV player. */
@Composable
private fun HowToWatch(deviceName: String) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
        Text("Watch on your TV", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(20.dp))
        listOf(
            "Turn on sharing in this app",
            "On your TV, open VLC, Nova or Kodi",
            "Go to UPnP or Local network",
            "Pick “$deviceName”",
        ).forEachIndexed { i, step ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(16.dp))
                Text(step, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Your phone and TV must be on the same Wi-Fi.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Asked on "Add folder": the Download folder (which the folder picker can't choose) or any other folder. */
@Composable
private fun AddFolderSheet(onDownloads: () -> Unit, onChooseFolder: () -> Unit, onDismiss: () -> Unit) {
    // Slide the sheet away first, then open the picker or permission prompt.
    Sheet(onDismiss) { hide ->
        AddFolderOptions(onDownloads = { hide(onDownloads) }, onChooseFolder = { hide(onChooseFolder) })
    }
}

@Composable
private fun AddFolderOptions(onDownloads: () -> Unit, onChooseFolder: () -> Unit) {
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            "Add to your TV",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        AddOption(R.drawable.ic_download, "Download folder", "Videos you've downloaded", onDownloads)
        AddOption(R.drawable.ic_folder, "Another folder", "Movies, Camera, SD card and more", onChooseFolder)
    }
}

@Composable
private fun AddOption(@DrawableRes icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent) {
        ListItem(
            leadingContent = { IconTile(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
            supportingContent = { Text(subtitle) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.padding(horizontal = 8.dp),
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
            "Add Download, or any folder with your videos.",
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
private fun SettingsTab(state: UiState, actions: UiActions, padding: PaddingValues, onHowToWatch: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var choosingIdle by remember { mutableStateOf(false) }
    var choosingIcon by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(padding)
            .padding(horizontal = 20.dp),
    ) {
        SectionLabel("Sharing")
        Group {
            SettingRow(R.drawable.ic_tv, "Name on your TV", state.deviceName, trailing = R.drawable.ic_edit) { renaming = true }
            RowDivider()
            SettingRow(
                R.drawable.ic_timer,
                "Turn off when idle",
                if (state.idleMinutes > 0) "After ${IdleTimer.label(state.idleMinutes)}" else "Never",
                trailing = R.drawable.ic_chevron_right,
                onClick = { choosingIdle = true },
            )
            RowDivider()
            SettingRow(
                R.drawable.ic_battery,
                "Battery saver",
                "Set to “No restrictions”",
                trailing = R.drawable.ic_chevron_right,
                onClick = actions.onOpenAppSettings,
            )
        }
        GroupNote("Keeps sharing going while the screen is off.")
        SectionLabel("Updates")
        Group {
            val update = state.update
            val newer = update.available
            if (newer != null) {
                SettingRow(R.drawable.ic_update, "Update to ${newer.version}", "You have ${state.version}",
                    trailing = R.drawable.ic_chevron_right, highlight = true, onClick = actions.onGetUpdate)
            } else {
                VersionRow(state.version, update, actions.onCheckUpdates)
            }
            RowDivider()
            SwitchRow(R.drawable.ic_sync, "Check automatically", "Once a day, from GitHub", update.autoCheck, actions.onAutoCheckChange)
        }
        SectionLabel("Appearance")
        Group {
            SettingRow(R.drawable.ic_notification, "App icon", state.appIcon.label,
                trailing = R.drawable.ic_chevron_right, onClick = { choosingIcon = true })
        }
        SectionLabel("Help & about")
        Group {
            SettingRow(R.drawable.ic_help, "How to watch on your TV", "VLC, Nova or Kodi",
                trailing = R.drawable.ic_chevron_right, onClick = onHowToWatch)
            RowDivider()
            SettingRow(R.drawable.ic_code, "Source code", "On GitHub", trailing = R.drawable.ic_chevron_right,
                onClick = actions.onOpenSource)
        }
        Spacer(Modifier.height(24.dp))
    }
    if (renaming) RenameDialog(state.deviceName, onDismiss = { renaming = false }, onSave = { actions.onRename(it); renaming = false })
    if (choosingIdle) {
        IdleDialog(state.idleMinutes, onDismiss = { choosingIdle = false }, onPick = { actions.onIdleChange(it); choosingIdle = false })
    }
    if (choosingIcon) {
        AppIconDialog(state.appIcon, onDismiss = { choosingIcon = false }, onPick = { actions.onAppIconChange(it); choosingIcon = false })
    }
}

/** True in the app's dark theme (which previews can set apart from the phone's). */
@Composable
private fun isDark(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Which icon the home screen shows: the same chair on white, on black, or on whichever suits the phone's theme. */
@Composable
private fun AppIconDialog(current: AppIcon, onDismiss: () -> Unit, onPick: (AppIcon) -> Unit) {
    val phoneIsDark = isDark()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App icon") },
        text = {
            Column {
                AppIcon.entries.forEach { icon ->
                    val dark = if (icon == AppIcon.MATCH_THEME) phoneIsDark else icon == AppIcon.DARK
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = icon == current, role = Role.RadioButton) { onPick(icon) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = icon == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier
                                .size(44.dp)
                                .background(if (dark) Color.Black else Color.White, CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(icon.label, style = MaterialTheme.typography.bodyLarge)
                            Text(icon.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "The home screen can take a few seconds to change. If the icon goes missing, add it again " +
                        "from your app list. Some phones only follow the theme after a restart.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** How long sharing may sit with nothing playing before it turns itself off. */
@Composable
private fun IdleDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn off when idle") },
        text = {
            Column {
                Text(
                    "Sharing turns off when nothing plays for:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                IdleTimer.CHOICES.forEach { minutes ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = minutes == current, role = Role.RadioButton) { onPick(minutes) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = minutes == current, onClick = null)
                        Spacer(Modifier.width(16.dp))
                        Text(IdleTimer.label(minutes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
                supportingText = { Text("Shown in VLC, Nova or Kodi on your TV") },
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
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val content = @Composable {
        ListItem(
            leadingContent = {
                if (highlight) IconTile(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
                else IconTile(icon)
            },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = trailing?.let { { Icon(painterResource(it), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
    if (onClick == null) content() else Surface(onClick = onClick, color = Color.Transparent) { content() }
}

/** The installed version, what the last check found, and a button to check now. */
@Composable
private fun VersionRow(version: String, update: UpdateUi, onCheck: () -> Unit) {
    ListItem(
        leadingContent = { IconTile(R.drawable.ic_info) },
        headlineContent = { Text("Version", fontWeight = FontWeight.Medium) },
        supportingContent = {
            Text(
                when {
                    update.checking -> "$version · Checking…"
                    update.upToDate -> "$version · Up to date"
                    else -> version
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = { TextButton(onClick = onCheck, enabled = !update.checking) { Text("Check") } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SwitchRow(@DrawableRes icon: Int, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(onClick = { onChange(!checked) }, color = Color.Transparent) {
        ListItem(
            leadingContent = { IconTile(icon) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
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

/** A short note under a group, like the footers in Android's own Settings. */
@Composable
private fun GroupNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = 76.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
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
    FolderUi("d", "Download", "Phone storage · videos only", isDownloads = true),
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
private fun Sample(
    dark: Boolean,
    status: AppState.Status,
    folders: List<FolderUi> = sampleFolders,
    tab: Tab = Tab.SHARE,
    update: UpdateUi = UpdateUi(upToDate = true),
    stopsAt: String? = null,
) {
    AppTheme(darkTheme = dark) {
        AppContent(UiState(status, "Xiaomi 17", folders, "0.3.1", update, stopsAt = stopsAt), UiActions(), tab)
    }
}

private val updateReady = UpdateUi(available = AppRelease("0.4.0", "https://github.com/"))

@Preview(name = "1 Share off", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOff() = Sample(false, AppState.Status())

@Preview(name = "2 Share on", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOn() = Sample(false, sharing)

@Preview(name = "3 Share on dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOnDark() = Sample(true, sharing)

@Preview(name = "4 Share no wifi", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoWifi() =
    Sample(false, AppState.Status(running = true, error = "Join the same Wi-Fi as your TV"))

@Preview(name = "5 Folders", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolders() = Sample(false, sharing, tab = Tab.FOLDERS)

@Preview(name = "6 Folders empty", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFoldersEmpty() = Sample(false, AppState.Status(), folders = emptyList(), tab = Tab.FOLDERS)

@Preview(name = "7 Settings", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettings() = Sample(false, sharing, tab = Tab.SETTINGS)

@Preview(name = "8 Settings dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettingsDark() = Sample(true, sharing, tab = Tab.SETTINGS)

@Preview(name = "9 Share no wifi dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoWifiDark() =
    Sample(true, AppState.Status(running = true, error = "Join the same Wi-Fi as your TV"))

private val downloadProblems = listOf(
    FolderUi("d", "Download", "Phone storage · videos only", isDownloads = true, videoAccess = VideoAccess.NONE),
    FolderUi("a", "Movies", "Phone storage"),
    FolderUi("e", null, null),
)

@Preview(name = "10 Folders problems", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolderProblems() = Sample(false, sharing, folders = downloadProblems, tab = Tab.FOLDERS)

@Preview(name = "11 Folders selected dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolderSelectedDark() = Sample(true, sharing, tab = Tab.FOLDERS,
    folders = listOf(sampleFolders[0].copy(videoAccess = VideoAccess.SELECTED)) + sampleFolders.drop(1))

/** A sheet's contents; the sheet itself is a popup, which previews can't draw. */
@Composable
private fun SampleSheet(dark: Boolean, content: @Composable () -> Unit) {
    AppTheme(darkTheme = dark) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape))
                }
                content()
            }
        }
    }
}

@Preview(name = "12 Add sheet", widthDp = 375)
@Composable private fun PreviewAddSheet() = SampleSheet(false) { AddFolderOptions(onDownloads = {}, onChooseFolder = {}) }

@Preview(name = "13 Add sheet dark", widthDp = 375)
@Composable private fun PreviewAddSheetDark() = SampleSheet(true) { AddFolderOptions(onDownloads = {}, onChooseFolder = {}) }

@Preview(name = "14 Share on, nothing playing", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareIdle() = Sample(false, sharing.copy(streams = emptyList()), stopsAt = "11:30 pm")

@Preview(name = "15 Share off, no folders", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoFolders() = Sample(false, AppState.Status(), folders = emptyList())

@Preview(name = "16 Folder sheet, no access", widthDp = 375)
@Composable private fun PreviewFolderSheetProblem() = SampleSheet(false) { FolderDetails(downloadProblems[0], {}, {}) }

@Preview(name = "17 Folder sheet", widthDp = 375)
@Composable private fun PreviewFolderSheet() = SampleSheet(false) { FolderDetails(sampleFolders[2], {}, {}) }

@Preview(name = "18 How to watch", widthDp = 375)
@Composable private fun PreviewHowToWatch() = SampleSheet(false) { HowToWatch("Xiaomi 17") }

@Preview(name = "19 Share on, nothing playing dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareIdleDark() = Sample(true, sharing.copy(streams = emptyList()))

@Preview(name = "20 Share off, no folders dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoFoldersDark() = Sample(true, AppState.Status(), folders = emptyList())

@Preview(name = "21 Folders problems dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolderProblemsDark() = Sample(true, sharing, folders = downloadProblems, tab = Tab.FOLDERS)

@Preview(name = "22 Folder sheet, no access dark", widthDp = 375)
@Composable private fun PreviewFolderSheetProblemDark() = SampleSheet(true) { FolderDetails(downloadProblems[0], {}, {}) }

@Preview(name = "23 How to watch dark", widthDp = 375)
@Composable private fun PreviewHowToWatchDark() = SampleSheet(true) { HowToWatch("Xiaomi 17") }

@Preview(name = "24 Share, update available", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareUpdate() = Sample(false, sharing.copy(streams = emptyList()), update = updateReady)

@Preview(name = "25 Settings, update available", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettingsUpdate() = Sample(false, sharing, tab = Tab.SETTINGS, update = updateReady)

@Preview(name = "26 Settings, update available dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettingsUpdateDark() = Sample(true, sharing, tab = Tab.SETTINGS, update = updateReady)

@Preview(name = "27 Share, update available dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareUpdateDark() = Sample(true, sharing.copy(streams = emptyList()), update = updateReady)

@Preview(name = "28 Share, turned off when idle", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareStoppedIdle() =
    Sample(false, AppState.Status(note = "Turned off after 1 hour with nothing playing"))

@Preview(name = "29 Idle dialog", widthDp = 375, heightDp = 600)
@Composable private fun PreviewIdleDialog() = AppTheme(darkTheme = false) { IdleDialog(60, {}, {}) }

@Preview(name = "30 App icon dialog", widthDp = 375, heightDp = 817)
@Composable private fun PreviewAppIconDialog() = AppTheme(darkTheme = false) { AppIconDialog(AppIcon.MATCH_THEME, {}, {}) }

@Preview(name = "31 App icon dialog dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewAppIconDialogDark() = AppTheme(darkTheme = true) { AppIconDialog(AppIcon.DARK, {}, {}) }
