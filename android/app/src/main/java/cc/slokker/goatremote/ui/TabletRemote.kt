package cc.slokker.goatremote.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import cc.slokker.goatremote.RemoteViewModel
import cc.slokker.goatremote.RemoteViewModel.Status
import cc.slokker.goatremote.Strings
import cc.slokker.goatremote.data.RemoteShape
import cc.slokker.goatremote.tv.Key
import kotlin.math.roundToInt

/** The pad gets a little more room than the panel. */
private const val PAD_SHARE = 1.1f / 2.1f

/** The narrowest an app may be in the Apps tab. */
private val APP_WIDTH = 150.dp

/** What the panel next to the pad shows. */
private enum class PanelTab(val tag: String, val label: () -> String) {
    KEYS("tab:keys", { Strings.keys }),
    APPS("tab:apps", { "Apps" }),
    NUMBERS("tab:numbers", { Strings.numbers }),
    SETTINGS("tab:settings", { Strings.settings }),
}

/**
 * The remote on a tablet: the pad as on a phone and, always open beside it, a panel with what a phone keeps in sheets
 * (the other keys, the apps, the numbers and the settings); Settings → Switch sides puts the pad on the right. Upright
 * the panel goes under the pad. The same on the iPad (TabletRemoteView.swift).
 *
 * [shortSide]: the shorter side of the window, in dp. The keys and the space around them grow with it.
 */
@Composable
internal fun TabletRemote(vm: RemoteViewModel, shape: RemoteShape, shortSide: Int, volumeVisible: Boolean, onSheet: (Sheet) -> Unit) {
    val scale = (shortSide / 800f).coerceIn(0.78f, 1.2f)
    val gap = 16.dp * scale
    val beside = shape == RemoteShape.BESIDE
    var chosen by rememberSaveable { mutableStateOf(PanelTab.KEYS) }
    // An Apple TV has no number keys. The choice is kept for when the TV changes back.
    val tabs = PanelTab.entries.filter { it != PanelTab.NUMBERS || vm.numberKeysApply }
    val tab = if (chosen in tabs) chosen else PanelTab.KEYS
    // The volume bar already shows the number; the pop-up over the pad stays for what the bar can't say.
    val popUp = volumeVisible && !(tab == PanelTab.KEYS && vm.showsVolume && vm.volumeProblem == null)

    var diagnostics by remember { mutableStateOf(false) }
    var tvPanel by remember { mutableStateOf(false) }
    if (diagnostics) DiagnosticsSheet { diagnostics = false }
    if (tvPanel) TvPanelSheet(vm) { tvPanel = false }
    LaunchedEffect(vm.closeSheets, vm.showKeyboard) {
        diagnostics = false
        tvPanel = false
    }
    // Here, so that the lists stay where they were when the tab changes or the tablet turns.
    val appsAt = rememberLazyGridState()
    val settingsAt = rememberScrollState()

    @Composable
    fun PadColumn(modifier: Modifier) = Column(modifier) {
        vm.nowPlaying?.let {
            NowCard(vm, it)
            Spacer(Modifier.height(gap))
        }
        Pad(vm, popUp, Modifier.weight(1f).fillMaxWidth(), largest = 560.dp, scale = (1.15f * scale).coerceAtLeast(1f))
    }

    @Composable
    fun Panel(modifier: Modifier) = Column(modifier.tray().padding(horizontal = 14.dp * scale).padding(top = 14.dp * scale)) {
        TabBar(tabs, tab, (46.dp * scale).coerceAtLeast(42.dp)) { chosen = it }
        Spacer(Modifier.height(12.dp * scale))
        val bottom = 14.dp * scale
        val room = Modifier.weight(1f).fillMaxWidth()
        when (tab) {
            PanelTab.KEYS -> {
                if (vm.showsVolume) {
                    VolumeBar(vm, Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.height(12.dp * scale))
                }
                KeysTab(vm, beside, 10.dp * scale, room.padding(bottom = bottom)) { onSheet(Sheet.CHANNELS) }
            }
            PanelTab.APPS -> BoxWithConstraints(room) {
                val columns = ((maxWidth + 12.dp) / (APP_WIDTH + 12.dp)).toInt().coerceAtLeast(2)
                AppsGrid(vm, columns, PaddingValues(bottom = bottom), Modifier.fillMaxSize(), appsAt)
            }
            PanelTab.NUMBERS -> NumberGrid(vm, vm.status == Status.Connected, room.padding(top = 4.dp * scale, bottom = 20.dp * scale), 22.dp * scale, 88.dp * scale)
            PanelTab.SETTINGS -> Column(room.verticalScroll(settingsAt).testTag("settings")) {
                OptionsList(vm, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp), tablet = true, sides = beside,
                    onTvPanel = { tvPanel = true }, onDiagnostics = { diagnostics = true })
            }
        }
    }

    CompositionLocalProvider(LocalPanelShape provides RoundedCornerShape(20.dp * scale)) {
        Column(
            Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 1400.dp).fillMaxWidth()
                .padding(horizontal = 24.dp * scale).padding(top = 10.dp, bottom = gap),
        ) {
            Header(vm, (1.15f * scale).coerceAtLeast(1f), RoundedCornerShape(10.dp)) { onSheet(Sheet.TVS) }
            Spacer(Modifier.height(gap))
            if (beside) {
                Sides(vm.switchSides, gap, Modifier.weight(1f)) {
                    PadColumn(Modifier.fillMaxHeight())
                    Panel(Modifier.fillMaxHeight())
                }
                Spacer(Modifier.height(gap))
                Sides(vm.switchSides, gap) {
                    Row(horizontalArrangement = Arrangement.SpaceEvenly) {
                        SideKey(Icons.Rounded.Keyboard, Strings.keyboard, "keyboard", vm.keyNames, scale) { vm.showKeyboard = true }
                        if (vm.hasChannels) {
                            SideKey(Icons.AutoMirrored.Rounded.PlaylistPlay, Strings.channels, "channels", vm.keyNames, scale) { onSheet(Sheet.CHANNELS) }
                        }
                        WindKey(vm, Key.REWIND, scale)
                        WindKey(vm, Key.FAST_FORWARD, scale)
                    }
                    Row(Modifier.padding(horizontal = gap), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) { MainKeys(vm, scale) }
                }
            } else {
                PadColumn(Modifier.weight(PAD_SHARE).fillMaxWidth())
                Spacer(Modifier.height(gap))
                Panel(Modifier.weight(1 - PAD_SHARE).fillMaxWidth())
                Spacer(Modifier.height(gap))
                // The keyboard and the channels are among the keys of the panel, so Back stays in the middle.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    WindKey(vm, Key.REWIND, scale)
                    MainKeys(vm, scale)
                    WindKey(vm, Key.FAST_FORWARD, scale)
                }
            }
        }
    }
}

/** The pad's part and the panel's, side by side. When they switch, each slides to its new place. */
@Composable
private fun Sides(switched: Boolean, gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val moved by animateFloatAsState(if (switched) 1f else 0f, tween(300), label = "sides")
    Layout(content, modifier) { (pad, panel), room ->
        val between = gap.roundToPx()
        val padWidth = ((room.maxWidth - between) * PAD_SHARE).roundToInt()
        val panelWidth = room.maxWidth - between - padWidth
        val first = pad.measure(room.copy(minWidth = padWidth, maxWidth = padWidth))
        val second = panel.measure(room.copy(minWidth = panelWidth, maxWidth = panelWidth))
        val height = maxOf(first.height, second.height)
        layout(room.maxWidth, height) {
            first.placeRelative(lerp(0, panelWidth + between, moved), (height - first.height) / 2)
            second.placeRelative(lerp(padWidth + between, 0, moved), (height - second.height) / 2)
        }
    }
}

/** Play/pause, the big Back and Home, as at the bottom of the phone. */
@Composable
private fun MainKeys(vm: RemoteViewModel, scale: Float) {
    val key = RoundedCornerShape(14.dp)
    PlayPauseKey(84.dp * scale, key) { vm.press(Key.PLAY_PAUSE) }
    GlassKey(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Strings.back, "key:back", 100.dp * scale, filled = true, shape = RoundedCornerShape(16.dp),
        onHold = { vm.hold(Key.BACK, it) }) { vm.press(Key.BACK) }
    GlassKey(Icons.Rounded.Home, Strings.home, "key:home", 84.dp * scale, shape = key, onHold = { vm.hold(Key.HOME, it) }) { vm.press(Key.HOME) }
}

@Composable
private fun WindKey(vm: RemoteViewModel, key: Key, scale: Float) {
    val back = key == Key.REWIND
    SideKey(if (back) Icons.Rounded.FastRewind else Icons.Rounded.FastForward, if (back) Strings.rewind else Strings.forward, "key:" + key.id,
        vm.keyNames, scale, onHold = { vm.hold(key, it) }) { vm.press(key) }
}

/** A small key with no background, wider than on a phone so that longer names fit. */
@Composable
private fun SideKey(icon: ImageVector, label: String, tag: String, named: Boolean, scale: Float, onHold: ((Boolean) -> Unit)? = null, onTap: () -> Unit) =
    SmallKey(icon, label, tag, named, scale = (1.2f * scale).coerceAtLeast(1f), width = 96.dp * scale, onHold = onHold, onTap = onTap)

/** The keys share the whole panel: four to a row beside the pad; six under it, with the keyboard and the channels. */
@Composable
private fun KeysTab(vm: RemoteViewModel, beside: Boolean, gap: Dp, modifier: Modifier, onChannels: () -> Unit) {
    val keys = buildList {
        addAll(moreKeys(vm))
        if (!beside) {
            add(PanelKey(Icons.Rounded.Keyboard, Strings.keyboard, "keyboard") { vm.showKeyboard = true })
            if (vm.hasChannels) add(PanelKey(Icons.AutoMirrored.Rounded.PlaylistPlay, Strings.channels, "channels", onTap = onChannels))
        }
    }
    val columns = if (beside) 4 else 6
    val rows = keys.chunked(columns)
    BoxWithConstraints(modifier.alpha(if (vm.status == Status.Connected) 1f else 0.4f).testTag("more-keys")) {
        val width = (maxWidth - gap * (columns - 1)) / columns
        val height = (maxHeight - gap * (rows.size - 1)) / rows.size
        val scale = minOf(width / 88.dp, height / 60.dp).coerceIn(0.85f, 1.25f)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in rows) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (key in row) {
                        MoreKey(key, Modifier.weight(1f).fillMaxHeight(), scale, RoundedCornerShape(12.dp), PaddingValues(horizontal = 4.dp))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The TV's volume, always in sight: the number is the TV's own, not a percentage. It only shows it; the keys change it. */
@Composable
private fun VolumeBar(vm: RemoteViewModel, modifier: Modifier) {
    val muted = vm.state.muted == true
    val volume = vm.state.volume
    val max = (vm.state.maxVolume ?: 100).coerceAtLeast(1)
    val level by animateFloatAsState(((volume ?: 0) / max.toFloat()).coerceIn(0f, 1f), label = "volume")
    val round = RoundedCornerShape(50)
    Row(modifier.fillMaxWidth().testTag("volume-bar"), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, null, tint = Theme.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(round).background(Theme.wheel)) {
            Box(Modifier.fillMaxWidth(level).fillMaxHeight().clip(round).background(if (muted) SolidColor(Theme.dim) else Theme.gradient))
        }
        Text(volume?.toString() ?: "", color = Theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, maxLines = 1,
            modifier = Modifier.width(40.dp))
    }
}

/**
 * The tabs of the panel, all the same width while the longest name fits; in some languages a long one takes room from
 * the others, and in a narrow panel the letters shrink too.
 */
@Composable
private fun TabBar(tabs: List<PanelTab>, selected: PanelTab, height: Dp, onSelect: (PanelTab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(10.dp)).background(Theme.chip).padding(4.dp)) {
        val measurer = rememberTextMeasurer()
        val style = LocalTextStyle.current.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val names = tabs.map { measurer.measure(it.label(), style, maxLines = 1).size.width.toFloat() }
        val room = constraints.maxWidth.toFloat()
        val margin = with(LocalDensity.current) { 10.dp.toPx() }
        val fit = ((room - margin * 2 * tabs.size) / names.sum()).coerceIn(0.6f, 1f)
        val even = names.max() * fit + margin * 2 <= room / tabs.size
        val spare = (room - names.sum() * fit) / tabs.size
        Row {
            tabs.forEachIndexed { i, tab ->
                val on = tab == selected
                Box(
                    Modifier.weight(if (even) 1f else names[i] * fit + spare).fillMaxHeight().clip(RoundedCornerShape(7.dp))
                        .background(if (on) Theme.primary else Color.Transparent)
                        .clickable { onSelect(tab) }
                        .semantics { this.selected = on; role = Role.Tab }
                        .testTag(tab.tag),
                    contentAlignment = Alignment.Center,
                ) { Text(tab.label(), color = if (on) Theme.onPrimary else Theme.dim, style = style, fontSize = style.fontSize * fit, maxLines = 1) }
            }
        }
    }
}
