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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sampathkosireddy.homemediaserver.AppIcon
import io.github.sampathkosireddy.homemediaserver.AppRelease
import io.github.sampathkosireddy.homemediaserver.AppSettings
import io.github.sampathkosireddy.homemediaserver.AppState
import io.github.sampathkosireddy.homemediaserver.R
import io.github.sampathkosireddy.homemediaserver.VideoAccess
import io.github.sampathkosireddy.homemediaserver.server.IdleTimer
import io.github.sampathkosireddy.homemediaserver.server.StreamSession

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
    /** Whether the phone's battery saver leaves the app alone; null if unknown. */
    val batteryFree: Boolean? = null,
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

/** The sheets that can be open, by name, so the open one survives turning the phone. */
private enum class SheetKind { ADD, HELP, RENAME, IDLE, ICON }

@Composable
fun AppContent(state: UiState, actions: UiActions, initialTab: Tab = Tab.SHARE) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var sheet by rememberSaveable { mutableStateOf<SheetKind?>(null) }
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    // The folder picker can't choose Download, so offer it separately until it's added.
    val startAdding = if (state.folders.any { it.isDownloads }) actions.onAddFolder else ({ sheet = SheetKind.ADD })
    Column(Modifier.fillMaxSize().background(Ink.page)) {
        Box(Modifier.weight(1f)) {
            Crossfade(targetState = tab, label = "tab") { current ->
                when (current) {
                    Tab.SHARE -> ShareTab(state, actions, onAddFolders = startAdding, onHowToWatch = { sheet = SheetKind.HELP })
                    Tab.FOLDERS -> FoldersTab(state.folders, onAdd = startAdding, onOpen = { openFolder = it })
                    Tab.SETTINGS -> SettingsTab(state, actions, onOpen = { sheet = it })
                }
            }
        }
        BottomBar(Tab.entries.map { BarItem(it.label, painterResource(it.icon)) }, tab.ordinal) { tab = Tab.entries[it] }
    }

    val closed = { sheet = null }
    when (sheet) {
        SheetKind.ADD -> AppSheet(closed) { close ->
            AddFolderOptions(
                onDownloads = { close(); actions.onAddDownloads() },
                onChooseFolder = { close(); actions.onAddFolder() },
            )
        }
        SheetKind.HELP -> AppSheet(closed) { HowToWatch(state.deviceName) }
        SheetKind.RENAME -> AppSheet(closed) { close -> RenameForm(state.deviceName) { actions.onRename(it); close() } }
        SheetKind.IDLE -> AppSheet(closed) { IdleChoice(state.idleMinutes, state.stopsAt, actions.onIdleChange) }
        SheetKind.ICON -> AppSheet(closed) { AppIconChoice(state.appIcon, actions.onAppIconChange) }
        null -> Unit
    }
    FolderSheet(state.folders, openFolder, actions, onClosed = { openFolder = null })
}

// -- Share tab -------------------------------------------------------------

@Composable
private fun ShareTab(state: UiState, actions: UiActions, onAddFolders: () -> Unit, onHowToWatch: () -> Unit) {
    val status = state.status
    val waitingForWifi = status.running && status.address == null
    val visible = status.running && !waitingForWifi
    TabScreen(headerHeight = 400.dp) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderButton(painterResource(R.drawable.ic_help), "How to watch on your TV", onHowToWatch)
            Spacer(Modifier.weight(1f))
            val stopsAt = state.stopsAt
            if (visible && stopsAt != null) {
                PillBadge(Color.White.copy(alpha = 0.22f)) {
                    Icon(painterResource(R.drawable.ic_timer), null, tint = Color.White, modifier = Modifier.size(24.dp))
                    HSpace(9.dp)
                    Text("Off at $stopsAt", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        ShareButton(
            sharing = status.running,
            warning = waitingForWifi,
            onClick = if (status.running) actions.onStop else actions.onStart,
        )
        VSpace(6.dp)
        StatusCard(state, waitingForWifi, visible)
        // Each thing to deal with is a card with the one button that deals with it.
        if (state.folders.isEmpty()) {
            VSpace(14.dp)
            AppCard {
                CardTitle("No Folders Yet")
                VSpace(20.dp)
                PrimaryButton("Add Folders", onClick = onAddFolders)
            }
        }
        state.update.available?.let {
            VSpace(14.dp)
            AppCard {
                CardTitle("Update Available", subtitle = "${it.version} · you have ${state.version}")
                VSpace(20.dp)
                PrimaryButton("Download", onClick = actions.onGetUpdate)
            }
        }
        // What's playing only matters once the TV can reach the phone.
        if (visible || status.streams.isNotEmpty()) {
            VSpace(14.dp)
            NowPlaying(status.streams)
        }
        // While not sharing, the chair in lines fills the space below the cards.
        if (!status.running) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (maxHeight >= 120.dp) {
                    Icon(
                        painterResource(R.drawable.ic_chair_outline),
                        contentDescription = null,
                        tint = Ink.accent.copy(alpha = 0.22f),
                        modifier = Modifier.heightIn(max = 240.dp).fillMaxHeight(0.8f).aspectRatio(1f),
                    )
                }
            }
        }
    }
}

// On the header: see-through white when off, solid white while sharing, amber while waiting for Wi-Fi.
private val WarningFill = Color(0xFFF2B33D)
private val WarningContent = Color(0xFF3D2600)

@Composable
private fun ShareButton(sharing: Boolean, warning: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(
        when {
            !sharing -> Color.White.copy(alpha = 0.25f)
            warning -> WarningFill
            else -> Color.White
        },
        label = "fill",
    )
    val content = when {
        !sharing -> Color.White
        warning -> WarningContent
        else -> OnWhiteTeal
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(212.dp), contentAlignment = Alignment.Center) {
            if (sharing) PulseRings(if (warning) WarningFill else Color.White)
            Surface(
                onClick = onClick,
                shape = CircleShape,
                color = fill,
                shadowElevation = if (sharing) 8.dp else 0.dp,
                modifier = Modifier
                    .size(154.dp)
                    .semantics { contentDescription = if (sharing) "Stop sharing" else "Start sharing" },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(
                        painterResource(if (sharing) R.drawable.ic_cast else R.drawable.ic_power),
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(50.dp),
                    )
                    VSpace(8.dp)
                    Text(if (sharing) "Tap to Stop" else "Tap to Share", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = content)
                }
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
                .size(154.dp)
                .graphicsLayer {
                    val scale = 1f + 0.38f * p
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - p) * 0.32f
                }
                .background(color, CircleShape)
        )
    }
}

/** Sharing or not, and where the TV finds the phone. */
@Composable
private fun StatusCard(state: UiState, waitingForWifi: Boolean, visible: Boolean) {
    val status = state.status
    AppCard(padding = 22.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    waitingForWifi -> "Waiting for Wi-Fi"
                    status.running -> "Sharing"
                    else -> "Not Sharing"
                },
                fontSize = 28.sp, fontWeight = FontWeight.Medium, color = Ink.text,
            )
            val failed = !status.running && status.error != null
            val line = when {
                waitingForWifi -> "Join the same Wi-Fi as your TV"
                status.running -> "On your TV as “${state.deviceName}”"
                else -> status.error ?: status.note
            }
            if (line != null) {
                VSpace(4.dp)
                Text(line, fontSize = 17.sp, color = if (failed) Ink.danger else Ink.muted, textAlign = TextAlign.Center)
            }
            if (visible && status.address != null) {
                VSpace(16.dp)
                AddressChip(status.address)
            } else if (!status.running && state.folders.isNotEmpty()) {
                VSpace(14.dp)
                InfoPill(if (state.folders.size == 1) "1 folder" else "${state.folders.size} folders")
            }
        }
    }
}

@Composable
private fun AddressChip(address: String) {
    Row(
        Modifier.height(56.dp).clip(CircleShape).background(Ink.chip).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_wifi), null, tint = Ink.accent, modifier = Modifier.size(24.dp))
        HSpace(10.dp)
        Text(address, fontSize = 19.sp, color = Ink.text)
    }
}

@Composable
private fun NowPlaying(streams: List<StreamSession>) {
    AppCard {
        CardTitle("Now Playing")
        VSpace(4.dp)
        if (streams.isEmpty()) EmptyLine("Nothing playing.")
        streams.forEach { StreamRow(it) }
    }
}

@Composable
private fun StreamRow(s: StreamSession) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        EmojiCircle("🎬")
        HSpace(14.dp)
        Column(Modifier.weight(1f)) {
            Text(s.fileName.substringBeforeLast('.'), fontSize = 20.sp, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(s.player, if (s.active) null else "Paused", s.percent?.let { "$it%" }).joinToString(" · "),
                fontSize = 16.sp, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            s.percent?.let { percent ->
                VSpace(9.dp)
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Ink.chip)) {
                    Box(
                        Modifier
                            .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (s.active) Ink.accent else Ink.faint),
                    )
                }
            }
        }
    }
}

/** A card's empty state: one short faint line. */
@Composable
private fun EmptyLine(text: String) {
    Text(text, fontSize = 18.sp, color = Ink.faint, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

// -- Folders tab -----------------------------------------------------------

@Composable
private fun FoldersTab(folders: List<FolderUi>, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    TabScreen(title = "Folders") {
        AppCard {
            CardTitle("Shared With Your TV", trailing = { AddButton("Add folder", onAdd) })
            VSpace(4.dp)
            if (folders.isEmpty()) EmptyLine("No folders yet.")
            folders.forEach { f -> FolderRow(f) { onOpen(f.key) } }
        }
    }
}

private enum class Tone { WARN, ERROR }

/** What's wrong with a folder: a short line for its row, and the full story for its sheet. */
private data class FolderProblem(val tone: Tone, val short: String, val detail: String, val fix: String?)

private fun FolderUi.problem(): FolderProblem? = when {
    isDownloads && videoAccess == VideoAccess.NONE -> FolderProblem(Tone.ERROR, "No access to videos",
        "Your TV can't see Download until you allow access to your videos.", "Allow Access")
    isDownloads && videoAccess == VideoAccess.SELECTED -> FolderProblem(Tone.WARN, "Only videos you picked",
        "Your TV sees only the videos you picked. Allow all videos to share the whole folder.", "Allow All Videos")
    name == null -> FolderProblem(Tone.ERROR, "Moved, or access removed",
        "This folder was moved or deleted, or Android took back access to it. Remove it, then add it again.", null)
    else -> null
}

@Composable
private fun FolderProblem.color(): Color = if (tone == Tone.ERROR) Ink.danger else Ink.warn

private val FolderUi.title: String get() = name ?: "Folder unavailable"

/** A picture for the folder, guessed from its name. */
private val FolderUi.emoji: String get() {
    val n = name?.lowercase() ?: return "⚠️"
    return when {
        isDownloads -> "📥"
        "camera" in n || "dcim" in n -> "📷"
        listOf("movie", "film", "video").any { it in n } -> "🎬"
        "series" in n || "show" in n -> "📺"
        "music" in n || "song" in n -> "🎵"
        else -> "📁"
    }
}

@Composable
private fun FolderRow(f: FolderUi, onClick: () -> Unit) {
    val problem = f.problem()
    ListRow(
        f.title,
        subtitle = problem?.short ?: f.location,
        subtitleColor = problem?.color() ?: Ink.muted,
        leading = { EmojiCircle(f.emoji, 52.dp) },
        trailing = { Chevron() },
        onClick = onClick,
    )
}

/** The open folder's sheet. It keeps showing the folder while it slides away after Remove. */
@Composable
private fun FolderSheet(folders: List<FolderUi>, openKey: String?, actions: UiActions, onClosed: () -> Unit) {
    if (openKey == null) return
    val current = folders.firstOrNull { it.key == openKey }
    val last = remember(openKey) { mutableStateOf<FolderUi?>(null) }
    if (current != null) SideEffect { last.value = current }
    val f = current ?: last.value
    if (f == null) {
        LaunchedEffect(openKey) { onClosed() }
        return
    }
    AppSheet(onClosed) { close ->
        FolderDetails(
            f,
            onFix = { close(); actions.onFixVideoAccess() },
            onRemove = { close(); actions.onRemoveFolder(f.key) },
        )
    }
}

/** A folder's sheet: what's wrong and how to fix it, and Remove, which asks first. */
@Composable
private fun ColumnScope.FolderDetails(f: FolderUi, onFix: () -> Unit, onRemove: () -> Unit, confirmAtFirst: Boolean = false) {
    val problem = f.problem()
    var confirming by remember(f.key) { mutableStateOf(confirmAtFirst) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        EmojiCircle(f.emoji)
        HSpace(14.dp)
        Column(Modifier.weight(1f)) {
            Text(f.title, fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            f.location?.let { Text(it, fontSize = 16.sp, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    VSpace(20.dp)
    if (confirming) {
        InlineConfirm(
            "Remove ${f.title} from your TV? Nothing is deleted from your phone.",
            keep = "Keep It",
            confirm = "Remove",
            onKeep = { confirming = false },
            onConfirm = onRemove,
        )
    } else {
        if (problem != null) {
            Text(problem.detail, fontSize = 18.sp, color = problem.color(), lineHeight = 24.sp)
            VSpace(20.dp)
            problem.fix?.let {
                PrimaryButton(it, onClick = onFix)
                VSpace(6.dp)
            }
        }
        TextLink(
            "Remove from TV",
            color = Ink.danger,
            modifier = Modifier.align(Alignment.CenterHorizontally),
            onClick = { confirming = true },
        )
    }
}

/** Asked on "Add folder": the Download folder (which the folder picker can't choose) or any other folder. */
@Composable
private fun ColumnScope.AddFolderOptions(onDownloads: () -> Unit, onChooseFolder: () -> Unit) {
    SheetTitle("Add to Your TV")
    ListRow("Download folder", subtitle = "Videos you've downloaded", leading = { EmojiCircle("📥") }, trailing = { Chevron() }, onClick = onDownloads)
    ListRow("Another folder", subtitle = "Movies, Camera, SD card and more", leading = { EmojiCircle("📁") }, trailing = { Chevron() }, onClick = onChooseFolder)
}

/** Steps for finding the phone in a TV player. */
@Composable
private fun ColumnScope.HowToWatch(deviceName: String) {
    SheetTitle("Watch on Your TV")
    listOf(
        "Turn on sharing in this app",
        "On your TV, open VLC, Nova or Kodi",
        "Go to UPnP or Local network",
        "Pick “$deviceName”",
    ).forEachIndexed { i, step ->
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Ink.chip), contentAlignment = Alignment.Center) {
                Text("${i + 1}", fontSize = 19.sp, fontWeight = FontWeight.Medium, color = Ink.accent)
            }
            HSpace(14.dp)
            Text(step, fontSize = 20.sp, color = Ink.text)
        }
    }
    VSpace(12.dp)
    Text("Your phone and TV must be on the same Wi-Fi.", fontSize = 17.sp, color = Ink.muted)
}

// -- Settings tab ----------------------------------------------------------

@Composable
private fun SettingsTab(state: UiState, actions: UiActions, onOpen: (SheetKind) -> Unit) {
    val update = state.update
    TabScreen(title = "Settings") {
        AppCard {
            CardTitle("Sharing")
            VSpace(4.dp)
            ListRow("Name on your TV", trailing = { Value(state.deviceName) }, onClick = { onOpen(SheetKind.RENAME) })
            ListRow("Turn off when idle", trailing = { Value(IdleTimer.label(state.idleMinutes)) }, onClick = { onOpen(SheetKind.IDLE) })
            ChecklistRow(
                "Battery saver",
                detail = if (state.batteryFree == true) "No restrictions" else "Set to “No restrictions”",
                done = state.batteryFree,
                action = "Open",
                onAction = actions.onOpenAppSettings,
            )
        }
        VSpace(14.dp)
        AppCard {
            CardTitle("Updates")
            VSpace(4.dp)
            val newer = update.available
            if (newer != null) {
                ListRow("Version ${newer.version}", subtitle = "You have ${state.version}",
                    trailing = { TextLink("Download", Modifier.offset(x = 14.dp), onClick = actions.onGetUpdate) })
            } else {
                ListRow(
                    "Version ${state.version}",
                    subtitle = when {
                        update.checking -> "Checking…"
                        update.upToDate -> "Up to date"
                        else -> null
                    },
                    trailing = { TextLink("Check", Modifier.offset(x = 14.dp), enabled = !update.checking, onClick = actions.onCheckUpdates) },
                )
            }
            ListRow(
                "Check automatically",
                trailing = { AppSwitch(update.autoCheck, actions.onAutoCheckChange) },
                onClick = { actions.onAutoCheckChange(!update.autoCheck) },
            )
        }
        VSpace(14.dp)
        AppCard {
            CardTitle("Appearance")
            VSpace(4.dp)
            ListRow("App icon", trailing = { Value(state.appIcon.shortLabel) }, onClick = { onOpen(SheetKind.ICON) })
        }
        VSpace(14.dp)
        AppCard {
            CardTitle("Help")
            VSpace(4.dp)
            ListRow("How to watch on your TV", trailing = { Chevron() }, onClick = { onOpen(SheetKind.HELP) })
            ListRow("Source code", trailing = { Chevron() }, onClick = actions.onOpenSource)
        }
    }
}

/** A setting's current value at the end of its row, with a chevron. */
@Composable
private fun Value(text: String) {
    Text(
        text, fontSize = 18.sp, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 180.dp),
    )
    HSpace(4.dp)
    Chevron()
}

/** Editor sheet for the name the TV shows. */
@Composable
private fun ColumnScope.RenameForm(current: String, onSave: (String) -> Unit) {
    // The cursor starts after the name, ready to change it.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(current, TextRange(current.length)))
    }
    val trimmed = field.text.trim()
    val valid = trimmed.isNotEmpty() && trimmed != current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    SheetTitle("Name on Your TV")
    OutlinedTextField(
        value = field,
        onValueChange = { if (it.text.length <= AppSettings.MAX_NAME_LENGTH) field = it },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        textStyle = TextStyle(fontSize = 20.sp, color = Ink.text),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (valid) onSave(trimmed) }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Ink.accent, unfocusedBorderColor = Ink.cardBorder, cursorColor = Ink.accent,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    VSpace(20.dp)
    PrimaryButton("Save", enabled = valid, onClick = { onSave(trimmed) })
}

/** Settings sheet: how long sharing may sit with nothing playing. A choice applies at once. */
@Composable
private fun ColumnScope.IdleChoice(current: Int, stopsAt: String?, onPick: (Int) -> Unit) {
    SheetTitle("Turn Off When Idle")
    Segmented(
        IdleTimer.CHOICES.map { if (it > 0 && it % 60 != 0) "$it min" else IdleTimer.label(it) },
        IdleTimer.CHOICES.indexOf(current),
        onSelect = { onPick(IdleTimer.CHOICES[it]) },
    )
    if (stopsAt != null) {
        VSpace(14.dp)
        Text("Off at $stopsAt if nothing plays", fontSize = 17.sp, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

private val AppIcon.shortLabel: String get() = when (this) {
    AppIcon.MATCH_THEME -> "Match phone"
    AppIcon.LIGHT -> "Light"
    AppIcon.DARK -> "Dark"
}

/** Settings sheet: which home-screen icon. A choice applies at once. */
@Composable
private fun ColumnScope.AppIconChoice(current: AppIcon, onPick: (AppIcon) -> Unit) {
    SheetTitle("App Icon")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon.entries.forEach { icon ->
            IconTile(icon, selected = icon == current, modifier = Modifier.weight(1f)) { onPick(icon) }
        }
    }
    VSpace(18.dp)
    Text(
        "If the icon goes missing, add it again from your app list.",
        fontSize = 16.sp, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun IconTile(icon: AppIcon, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Ink.surface)
                .border(if (selected) 2.5.dp else 1.5.dp, if (selected) Ink.accent else Ink.cardBorder, shape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(top = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconPreview(icon)
            VSpace(12.dp)
            Text(icon.shortLabel, fontSize = 17.sp, color = Ink.text, maxLines = 1)
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Ink.button),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_check), null, tint = Ink.onButton, modifier = Modifier.size(16.dp)) }
        }
    }
}

/** The chair on white, on black, or on both halves for "Match phone". */
@Composable
private fun IconPreview(icon: AppIcon) {
    val shape = RoundedCornerShape(24.dp)
    val border = Ink.cardBorder
    Box(
        Modifier
            .size(78.dp)
            .clip(shape)
            .drawBehind {
                drawRect(if (icon == AppIcon.LIGHT) Color.White else Color.Black)
                if (icon == AppIcon.MATCH_THEME) {
                    drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(0f, size.height); close() }, Color.White)
                }
            }
            .border(1.dp, border, shape),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(60.dp))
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
private val updateReady = UpdateUi(available = AppRelease("0.4.0", "https://github.com/"))
private val downloadProblems = listOf(
    FolderUi("d", "Download", "Phone storage · videos only", isDownloads = true, videoAccess = VideoAccess.NONE),
    FolderUi("a", "Movies", "Phone storage"),
    FolderUi("b", "Camera", "Phone storage › DCIM", isDownloads = false),
    FolderUi("e", null, null),
)

@Composable
private fun Sample(
    dark: Boolean,
    status: AppState.Status,
    folders: List<FolderUi> = sampleFolders,
    tab: Tab = Tab.SHARE,
    update: UpdateUi = UpdateUi(upToDate = true),
    stopsAt: String? = null,
    batteryFree: Boolean? = true,
) {
    AppTheme(dark = dark) {
        AppContent(UiState(status, "Xiaomi 17", folders, "0.3.1", update, stopsAt = stopsAt, batteryFree = batteryFree), UiActions(), tab)
    }
}

/** A sheet's contents on a sheet-shaped background; the real sheet is a popup, which previews can't draw. */
@Composable
private fun SampleSheet(dark: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AppTheme(dark = dark) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(if (dark) Color(0xFF05060A) else Color(0xFF9AA0A8))
                .padding(top = 40.dp)
                .background(Ink.page, RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
                .padding(horizontal = 22.dp)
                .padding(top = 48.dp, bottom = 30.dp),
        ) { content() }
    }
}

@Preview(name = "01 Share off", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOff() = Sample(false, AppState.Status())

@Preview(name = "02 Share on", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOn() = Sample(false, sharing, stopsAt = "11:30 pm")

@Preview(name = "03 Share on dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareOnDark() = Sample(true, sharing, stopsAt = "11:30 pm")

@Preview(name = "04 Share waiting for Wi-Fi", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoWifi() =
    Sample(false, AppState.Status(running = true, error = "Join the same Wi-Fi as your TV"))

@Preview(name = "05 Share on, nothing playing, dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareIdleDark() = Sample(true, sharing.copy(streams = emptyList()), stopsAt = "11:30 pm")

@Preview(name = "06 Share off, no folders", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareNoFolders() = Sample(false, AppState.Status(), folders = emptyList())

@Preview(name = "07 Share off, update, dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareUpdateDark() =
    Sample(true, AppState.Status(note = "Turned off after 1 hour with nothing playing"), update = updateReady)

@Preview(name = "08 Share, couldn't start", widthDp = 375, heightDp = 817)
@Composable private fun PreviewShareFailed() = Sample(false, AppState.Status(error = "Couldn't start sharing"))

@Preview(name = "09 Folders", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolders() = Sample(false, sharing, tab = Tab.FOLDERS)

@Preview(name = "10 Folders problems dark", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFolderProblemsDark() = Sample(true, sharing, folders = downloadProblems, tab = Tab.FOLDERS)

@Preview(name = "11 Folders empty", widthDp = 375, heightDp = 817)
@Composable private fun PreviewFoldersEmpty() = Sample(false, AppState.Status(), folders = emptyList(), tab = Tab.FOLDERS)

@Preview(name = "12 Settings", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettings() = Sample(false, sharing, tab = Tab.SETTINGS)

@Preview(name = "13 Settings dark, update, battery not set", widthDp = 375, heightDp = 817)
@Composable private fun PreviewSettingsDark() =
    Sample(true, sharing, tab = Tab.SETTINGS, update = updateReady, batteryFree = false)

@Preview(name = "14 Add sheet", widthDp = 375)
@Composable private fun PreviewAddSheet() = SampleSheet(false) { AddFolderOptions(onDownloads = {}, onChooseFolder = {}) }

@Preview(name = "15 How to watch dark", widthDp = 375)
@Composable private fun PreviewHowToWatchDark() = SampleSheet(true) { HowToWatch("Xiaomi 17") }

@Preview(name = "16 Folder sheet, no access", widthDp = 375)
@Composable private fun PreviewFolderSheetProblem() = SampleSheet(false) { FolderDetails(downloadProblems[0], {}, {}) }

@Preview(name = "17 Folder sheet, confirm remove, dark", widthDp = 375)
@Composable private fun PreviewFolderSheetConfirm() = SampleSheet(true) { FolderDetails(sampleFolders[2], {}, {}, confirmAtFirst = true) }

@Preview(name = "18 Rename sheet", widthDp = 375)
@Composable private fun PreviewRename() = SampleSheet(false) { RenameForm("Xiaomi 17") {} }

@Preview(name = "19 Idle sheet dark", widthDp = 375)
@Composable private fun PreviewIdleDark() = SampleSheet(true) { IdleChoice(60, "11:30 pm") {} }

@Preview(name = "20 App icon sheet", widthDp = 375)
@Composable private fun PreviewAppIcon() = SampleSheet(false) { AppIconChoice(AppIcon.MATCH_THEME) {} }

@Preview(name = "21 App icon sheet dark", widthDp = 375)
@Composable private fun PreviewAppIconDark() = SampleSheet(true) { AppIconChoice(AppIcon.DARK) {} }
