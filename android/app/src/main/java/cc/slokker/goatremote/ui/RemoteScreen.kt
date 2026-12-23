package cc.slokker.goatremote.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.ui.semantics.selected
import cc.slokker.goatremote.RemoteLayout
import cc.slokker.goatremote.data.TvChannel
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.slokker.goatremote.L
import cc.slokker.goatremote.Lf
import cc.slokker.goatremote.Strings
import cc.slokker.goatremote.text
import cc.slokker.goatremote.RemoteViewModel
import cc.slokker.goatremote.RemoteViewModel.Status
import cc.slokker.goatremote.data.AppCatalog
import cc.slokker.goatremote.data.OnScreen
import cc.slokker.goatremote.data.RemoteShape
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.Key
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Sheet { APPS, CHANNELS, MORE, TVS, ADD }

/**
 * O comando, com o visual do GoatTV: em cima o nome da TV (tocar escolhe outra), som e ligar; o canal do GoatTV quando
 * ele está a dar; ao meio a superfície de toque ou as setas; em baixo play/pausa, voltar e início, e por cima destes uma
 * fila com teclado, apps, recuar/avançar e mais. On a tablet the rest is beside the pad instead of in sheets: see
 * [TabletRemote].
 */
@Composable
fun RemoteScreen(vm: RemoteViewModel) {
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var volumeVisible by remember { mutableStateOf(false) }

    LaunchedEffect(vm.volumeChanged) {
        if (vm.volumeChanged == 0) return@LaunchedEffect
        volumeVisible = true
        delay(Gestures.VOLUME_HUD_MS)
        volumeVisible = false
    }
    LaunchedEffect(vm.closeSheets) { sheet = null }
    LaunchedEffect(vm.showKeyboard) { if (vm.showKeyboard) sheet = null }

    val window = LocalConfiguration.current
    val shape = RemoteShape.of(window.screenWidthDp, window.screenHeightDp)
    if (shape == RemoteShape.PHONE) PhoneRemote(vm, volumeVisible) { sheet = it }
    else TabletRemote(vm, shape, minOf(window.screenWidthDp, window.screenHeightDp), volumeVisible) { sheet = it }

    if (vm.showKeyboard) KeyboardSheet(vm) { vm.showKeyboard = false }
    when (sheet) {
        Sheet.APPS -> AppsSheet(vm) { sheet = null }
        Sheet.CHANNELS -> ChannelsSheet(vm) { sheet = null }
        Sheet.MORE -> MoreSheet(vm) { sheet = null }
        Sheet.TVS -> TvsSheet(vm, onAdd = { sheet = Sheet.ADD }) { sheet = null }
        Sheet.ADD -> AddTvSheet(vm) { sheet = null }
        null -> Unit
    }
}

@Composable
private fun PhoneRemote(vm: RemoteViewModel, volumeVisible: Boolean, onSheet: (Sheet) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 12.dp)) {
        Header(vm) { onSheet(Sheet.TVS) }
        val now = vm.nowPlaying
        if (now != null) {
            Spacer(Modifier.height(14.dp))
            NowCard(vm, now)
        }
        Spacer(Modifier.height(12.dp))
        Pad(vm, volumeVisible, Modifier.weight(1f).fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        // As teclas pequenas, com o nome por baixo (Mais → Opções → Nomes das teclas), direto no fundo.
        val names = vm.keyNames
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            SmallKey(Icons.Rounded.Keyboard, Strings.keyboard, "keyboard", names) { vm.showKeyboard = true }
            SmallKey(Icons.Rounded.Apps, "Apps", "apps", names) { onSheet(Sheet.APPS) }
            // Com o GoatTV a dar um canal, a lista abre-se no cartão dele.
            if (vm.hasChannels) SmallKey(Icons.AutoMirrored.Rounded.PlaylistPlay, Strings.channels, "channels", names) { onSheet(Sheet.CHANNELS) }
            SmallKey(Icons.Rounded.FastRewind, Strings.rewind, "key:rewind", names, onHold = { vm.hold(Key.REWIND, it) }) { vm.press(Key.REWIND) }
            SmallKey(Icons.Rounded.FastForward, Strings.forward, "key:fastForward", names, onHold = { vm.hold(Key.FAST_FORWARD, it) }) {
                vm.press(Key.FAST_FORWARD)
            }
            SmallKey(Icons.Rounded.MoreHoriz, Strings.more, "more", names) { onSheet(Sheet.MORE) }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            PlayPauseKey { vm.press(Key.PLAY_PAUSE) }
            GlassKey(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Strings.back, "key:back", 91.dp, filled = true, shape = RoundedCornerShape(12.dp),
                onHold = { vm.hold(Key.BACK, it) }) {
                vm.press(Key.BACK)
            }
            GlassKey(Icons.Rounded.Home, Strings.home, "key:home", 70.dp, shape = KEY_SHAPE, onHold = { vm.hold(Key.HOME, it) }) { vm.press(Key.HOME) }
        }
    }
}

/**
 * O meio do comando: a superfície, as setas ou os números, com o interruptor dos modos no canto e o volume por cima.
 * On a tablet ([largest] is bigger) the arrows grow, and the numbers are left to the tab they have there.
 */
@Composable
internal fun Pad(vm: RemoteViewModel, volumeVisible: Boolean, modifier: Modifier, largest: Dp = PHONE_WHEEL, scale: Float = 1f) {
    val tablet = largest > PHONE_WHEEL
    Box(modifier) {
        val connected = vm.status == Status.Connected
        // A ligar (a abrir a app, a voltar de segundo plano) fica o comando escolhido, esbatido até a TV responder.
        val live = connected || vm.status == Status.Connecting
        val layout = if (tablet && vm.shownLayout == RemoteLayout.NUMBERS) RemoteLayout.DPAD else vm.shownLayout
        if (live && layout == RemoteLayout.DPAD) {
            Dpad(vm, ready = connected, largest)
        } else if (live && layout == RemoteLayout.NUMBERS) {
            NumberPad(vm, ready = connected)
        } else {
            TouchSurface(vm)
            SurfaceInfo(vm)
        }
        if (live) LayoutSwitch(vm, layout, numbers = vm.numbersAvailable && !tablet, scale, Modifier.align(Alignment.TopEnd).padding(12.dp * scale))
        androidx.compose.animation.AnimatedVisibility(
            visible = volumeVisible,
            // On a tablet it goes in the free corner, level with the switch: over the bigger wheel it would hide an arrow.
            modifier = if (tablet) Modifier.align(Alignment.TopStart).padding(12.dp * scale).padding(end = 90.dp * scale)
            else Modifier.align(Alignment.TopCenter).padding(top = 60.dp),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) { Box(if (tablet) Modifier.heightIn(min = 36.dp * scale) else Modifier, contentAlignment = Alignment.CenterStart) { VolumeHud(vm) } }
    }
}

/** The biggest wheel of arrows on a phone. */
private val PHONE_WHEEL = 320.dp

@Composable
internal fun PlayPauseKey(size: Dp = 70.dp, shape: Shape = KEY_SHAPE, onTap: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val scale = size / 70.dp
    Row(
        Modifier.size(size).glass(shape, pressed).pressable(onTap) { pressed = it }
            .semantics { contentDescription = Strings.playPause }
            .testTag("key:playPause"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Theme.text, modifier = Modifier.size(24.dp * scale))
        Icon(Icons.Rounded.Pause, null, tint = Theme.text, modifier = Modifier.size(22.dp * scale).offset(x = (-4).dp * scale))
    }
}

/** Uma tecla pequena por baixo da área das setas: o símbolo e, com [named], o nome por baixo. Sem fundo. */
@Composable
internal fun SmallKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    named: Boolean,
    scale: Float = 1f,
    width: Dp = 56.dp,
    onHold: ((Boolean) -> Unit)? = null,
    onTap: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    Column(
        Modifier.size(width, (if (named) 52.dp else 48.dp) * scale).clip(KEY_SHAPE)
            .background(if (pressed) Theme.surfaceHigh else Color.Transparent)
            .pressable(onTap, onHold) { pressed = it }
            .semantics { contentDescription = label; role = Role.Button }
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = Theme.text, modifier = Modifier.size(21.dp * scale))
        if (named) {
            Spacer(Modifier.height(4.dp * scale))
            Text(label, color = Theme.dim, fontSize = 10.sp * scale, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Ao centro, o nome da TV (tocar abre as TVs) com o estado por baixo; o som à esquerda e ligar à direita.
 */
@Composable
internal fun Header(vm: RemoteViewModel, scale: Float = 1f, keyShape: Shape = KEY_SHAPE, onTvs: () -> Unit) {
    val muted = vm.state.muted == true
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassKey(Icons.Rounded.VolumeOff, Strings.mute, "key:mute", 42.dp * scale, if (muted) Theme.accent else Theme.text, shape = keyShape) {
            vm.press(Key.MUTE)
        }
        Column(
            Modifier.weight(1f).padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onTvs)
                .semantics { contentDescription = Strings.tvs }
                .testTag("tv-menu"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(vm.current?.name ?: "GoatRemote", color = Theme.text, fontSize = 25.sp * scale, fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Theme.dim, modifier = Modifier.padding(start = 2.dp).size(22.dp * scale))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor(vm)))
                Spacer(Modifier.width(7.dp))
                Text(subtitle(vm), color = Theme.dim, fontSize = 15.sp * scale, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        GlassKey(Icons.Rounded.PowerSettingsNew, Strings.power, "key:power", 42.dp * scale, if (vm.state.isOn == false) Theme.dim else Theme.power, shape = keyShape) {
            vm.press(Key.POWER)
        }
    }
}

/** Os botões do comando: quadrados de cantos redondos, como no GoatTV. */
private val KEY_SHAPE = RoundedCornerShape(8.dp)
/** A área das setas, da superfície e dos números, e o cartão do canal: num tablet, com os cantos mais redondos. */
internal val LocalPanelShape = staticCompositionLocalOf { RoundedCornerShape(12.dp) }

/** O tabuleiro liso da área das setas (sem o brilho de antes). */
@Composable
internal fun Modifier.tray(): Modifier = clip(LocalPanelShape.current).background(Theme.card)

/**
 * The channel GoatTV is playing, on one line: logo, programme (or channel), number · channel · time left, and the
 * previous/next channel keys. The programme's progress runs as a thin line along the bottom edge. The list opens from
 * the Channels key below.
 */
@Composable
internal fun NowCard(vm: RemoteViewModel, channel: TvChannel) {
    // Com o /now do GoatTV: o programa, quanto falta e a barra; sem ele, só o canal.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    val programme = vm.nowInfo?.takeIf { it.current == channel.key }?.now?.takeIf { it.startMs <= now && it.endMs > now }
    Box(Modifier.fillMaxWidth().tray().testTag("now-card")) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(vm, channel, 48.dp, 34.dp, Theme.surfaceHigh)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(programme?.title ?: channel.name, color = Theme.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val parts = if (programme != null) listOfNotNull(channel.num?.toString(), channel.name,
                    Lf("{0} min left", "faltam {0} min", ((programme.endMs - now) / 60_000 + 1).toInt()))
                else listOfNotNull("GoatTV", channel.num?.toString())
                Text(parts.joinToString(" · "), color = Theme.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp).then(if (programme != null) Modifier.testTag("now-programme") else Modifier))
            }
            Spacer(Modifier.width(8.dp))
            ZapKey(Icons.Rounded.KeyboardArrowDown, Strings.previousChannel, "zap:previous") { vm.zap(-1) }
            Spacer(Modifier.width(6.dp))
            ZapKey(Icons.Rounded.KeyboardArrowUp, Strings.nextChannel, "zap:next") { vm.zap(1) }
        }
        if (programme != null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Theme.line)) {
                Box(Modifier.fillMaxWidth(programme.progress(now)).fillMaxHeight().background(Theme.accent))
            }
        }
    }
}

@Composable
private fun ZapKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, onTap: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(46.dp).glass(KEY_SHAPE, pressed)
            .pressable(onTap) { pressed = it }
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Theme.text, modifier = Modifier.size(24.dp)) }
}

/** Superfície de toque, setas ou números; a escolha fica guardada. */
@Composable
private fun LayoutSwitch(vm: RemoteViewModel, shown: RemoteLayout, numbers: Boolean, scale: Float, modifier: Modifier) {
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(Theme.chip).padding(3.dp)) {
        for ((layout, icon, label) in listOfNotNull(
            Triple(RemoteLayout.TOUCH, Icons.Rounded.TouchApp, Strings.touchSurface),
            Triple(RemoteLayout.DPAD, Icons.Rounded.Gamepad, Strings.arrows),
            Triple(RemoteLayout.NUMBERS, Icons.Rounded.Dialpad, Strings.numbers).takeIf { numbers },
        )) {
            val on = shown == layout
            Box(
                Modifier.size(38.dp * scale, 30.dp * scale).clip(RoundedCornerShape(6.dp)).background(if (on) Theme.primary else Color.Transparent)
                    .clickable { vm.changeLayout(layout) }
                    .semantics { contentDescription = label; selected = on }
                    .testTag("layout:" + layout.name.lowercase()),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (on) Theme.onPrimary else Theme.dim, modifier = Modifier.size(17.dp * scale)) }
        }
    }
}

/**
 * Os números, como num comando físico, com o último canal e o guia ao lado do 0 (antes estavam no Mais). Ficam ao
 * centro do espaço por baixo do interruptor dos modos (48 dp: 12 de margem + 36 dele), com a mesma folga em cima e em baixo.
 */
@Composable
private fun NumberPad(vm: RemoteViewModel, ready: Boolean) =
    NumberGrid(vm, ready, Modifier.fillMaxSize().tray().padding(start = 20.dp, end = 20.dp, top = 60.dp, bottom = 12.dp))

/** The twelve number keys in the middle of the space they get, up to [largest] each. */
@Composable
internal fun NumberGrid(vm: RemoteViewModel, ready: Boolean, modifier: Modifier, gap: Dp = 26.dp, largest: Dp = 72.dp) {
    BoxWithConstraints(modifier.testTag("numbers"), contentAlignment = Alignment.Center) {
        val side = minOf((maxWidth - gap * 2) / 3, (maxHeight - gap * 3) / 4, largest)
        Column(Modifier.alpha(if (ready) 1f else 0.4f), verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 0 until 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 1..3) DigitPadKey(vm, row * 3 + col, side)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                LabelPadKey(vm, Key.LAST_CHANNEL, Icons.Rounded.History, Strings.lastCh, side)
                DigitPadKey(vm, 0, side)
                LabelPadKey(vm, Key.GUIDE, Icons.Rounded.ListAlt, Strings.guide, side)
            }
        }
    }
}

@Composable
private fun DigitPadKey(vm: RemoteViewModel, digit: Int, side: androidx.compose.ui.unit.Dp) {
    PadKey(vm, Key.digit(digit), "$digit", "num:$digit", side) {
        Text("$digit", color = Theme.text, fontSize = (side.value * 0.32f).sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LabelPadKey(vm: RemoteViewModel, key: Key, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, side: androidx.compose.ui.unit.Dp) {
    PadKey(vm, key, label, "key:" + key.id, side) {
        Icon(icon, null, tint = Theme.text, modifier = Modifier.centreClock(icon, side * 0.3f).size(side * 0.3f))
    }
}

@Composable
private fun PadKey(vm: RemoteViewModel, key: Key, label: String, tag: String, side: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(side).clip(CircleShape)
            .background(if (pressed) Theme.surfacePressed else Theme.surfaceHigh)
            .border(1.dp, Theme.wheel, CircleShape)
            .pressable({ vm.press(key) }) { pressed = it }
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun statusColor(vm: RemoteViewModel) = when (vm.status) {
    Status.Connected -> if (vm.state.isOn == false) Theme.dim else Theme.green
    Status.Connecting -> Theme.orange
    Status.NoTv -> Theme.dim
    else -> Theme.power
}

private fun subtitle(vm: RemoteViewModel): String = when (vm.status) {
    Status.Connected -> screenLabel(vm)
    Status.Connecting -> Strings.connecting
    Status.NotPaired -> Strings.notPaired
    is Status.Unreachable -> Strings.cantReachIt
    Status.NoTv -> ""
}

private fun onScreen(vm: RemoteViewModel) = OnScreen.of(vm.state.isOn, vm.state.currentApp, vm.current?.kind)

/** O que está no ecrã da TV: o subtítulo do cabeçalho e a marca-d'água da superfície dizem o mesmo. */
private fun screenLabel(vm: RemoteViewModel): String = when (onScreen(vm)) {
    OnScreen.OFF -> Strings.tvIsOff
    OnScreen.APP -> vm.state.currentApp.orEmpty().let { id -> vm.installedApps.firstOrNull { it.pkg == id }?.label ?: AppCatalog.name(id) }
    // A Apple TV não diz que app está aberta.
    OnScreen.APPLE_TV -> "Apple TV"
    OnScreen.HOME -> Strings.homeScreen
}

/** Dentro da superfície: a app aberta em marca-d'água, ou o que se passa com a ligação (com o que fazer). */
@Composable
private fun SurfaceInfo(vm: RemoteViewModel) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val s = vm.status) {
            Status.Connected -> {
                val watermark = Theme.text.copy(alpha = if (Theme.dark) 0.13f else 0.22f)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 20.dp).testTag("status")) {
                    Icon(
                        when (onScreen(vm)) {
                            OnScreen.OFF -> Icons.Rounded.Bedtime
                            OnScreen.APP -> Icons.Rounded.LiveTv
                            OnScreen.APPLE_TV -> Icons.Rounded.Tv
                            OnScreen.HOME -> Icons.Rounded.Home
                        },
                        null, tint = watermark, modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        screenLabel(vm),
                        color = watermark, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    )
                }
                Text(
                    Strings.swipeToMoveTapToSelect,
                    color = Theme.faint.copy(alpha = 0.25f), fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp, start = 20.dp, end = 20.dp),
                )
            }
            Status.Connecting -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Theme.dim, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(12.dp))
                Text(Strings.connectingToTheTv, color = Theme.dim, fontSize = 13.sp)
            }
            Status.NotPaired -> Notice(
                Icons.Rounded.Link,
                Strings.thisTvDoesntKnowThisPhone,
                Strings.pairAgainTheTvWillShow,
                Strings.pair,
            ) { vm.repairCurrent() }
            is Status.Unreachable -> Notice(
                Icons.Rounded.WifiOff,
                Strings.cantReachTheTv,
                Strings.isItOnAndOnThe + s.why,
                Strings.tryAgain,
            ) { vm.reconnect() }
            Status.NoTv -> Unit
        }
    }
}

@Composable
private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, button: String, action: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
        Icon(icon, null, tint = Theme.accent, modifier = Modifier.size(38.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, color = Theme.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detail, color = Theme.dim, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 4)
        Spacer(Modifier.height(16.dp))
        Button(onClick = action, colors = ButtonDefaults.buttonColors(containerColor = Theme.accent)) { Text(button) }
    }
}

/** O volume da TV por um bocado, quando muda (ou porque não dá, na Apple TV sem HDMI-CEC). */
@Composable
private fun VolumeHud(vm: RemoteViewModel) {
    val shape = RoundedCornerShape(50)
    val problem = vm.volumeProblem
    if (problem != null) {
        Row(Modifier.padding(horizontal = 16.dp).glass(shape).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Warning, null, tint = Theme.text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(problem.text, color = Theme.text, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        return
    }
    if (!vm.state.volumeControl) {
        Row(Modifier.padding(horizontal = 16.dp).glass(shape).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.VolumeOff, null, tint = Theme.text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(Strings.theAppleTvCantChangeThis,
                color = Theme.text, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        return
    }
    vm.volumePressed?.let { key ->
        // Sem valor para mostrar (HDMI-CEC): só o que se carregou.
        Row(Modifier.height(30.dp).glass(shape).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(when (key) {
                Key.MUTE -> Icons.Rounded.VolumeOff
                Key.VOLUME_UP -> Icons.Rounded.VolumeUp
                else -> Icons.Rounded.VolumeDown
            }, null, tint = Theme.text, modifier = Modifier.size(16.dp))
        }
        return
    }
    val max = (vm.state.maxVolume ?: 100).toFloat()
    val level = if (max > 0) (vm.state.volume ?: 0) / max else 0f
    val muted = vm.state.muted == true
    Row(Modifier.height(30.dp).glass(shape).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, null, tint = Theme.text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(120.dp).height(5.dp).clip(shape).background(Theme.faint)) {
            Box(Modifier.fillMaxWidth(level.coerceIn(0f, 1f)).height(5.dp).clip(shape)
                .background(if (muted) androidx.compose.ui.graphics.SolidColor(Theme.dim) else Theme.gradient))
        }
        Spacer(Modifier.width(10.dp))
        // O número da TV (o mesmo que ela mostra), não uma percentagem.
        Text("${vm.state.volume ?: 0}", color = Theme.text, fontSize = 13.sp, modifier = Modifier.width(28.dp), textAlign = TextAlign.End)
    }
}

private class Ripple(val id: Int, val point: Offset, val strong: Boolean)

/** A superfície de toque. Deslizar anda (um passo por cada bocado de dedo), tocar é OK, manter é OK longo. */
@Composable
private fun TouchSurface(vm: RemoteViewModel) {
    val ripples = remember { mutableStateListOf<Ripple>() }
    var nextRipple by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { Gestures.Touch.STEP_DP.dp.toPx() }
    DisposableEffect(vm.keyHold) { onDispose { vm.keyHold.end() } }

    fun addRipple(point: Offset, strong: Boolean = false) {
        val ripple = Ripple(nextRipple++, point, strong)
        ripples.add(ripple)
        scope.launch {
            delay(500)
            ripples.remove(ripple)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().tray()
            .semantics { contentDescription = Strings.touchSurface; customActions = moveActions(vm) }
            .testTag("touchpad")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val start = awaitFirstDown().position
                    var anchor = start
                    var moved = false
                    var holding: Key? = null
                    // Dedo parado depois de deslizar: a mesma direção repete-se, cada vez mais depressa.
                    var repeating: Job? = null
                    val key = Key.CENTER
                    val timer: Job = vm.keyHold.later(scope) {
                        delay(Gestures.Touch.HOLD_MS)
                        if (!moved) {
                            holding = key
                            vm.hold(key, true)
                            vm.keyHold.longStarted(key) { vm.hold(it, false) }
                            addRipple(start, strong = true)
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        change.consume()
                        if (holding != null) continue
                        val dx = change.position.x - anchor.x
                        val dy = change.position.y - anchor.y
                        if (abs(dx) >= step || abs(dy) >= step) {
                            timer.cancel()
                            repeating?.cancel()
                            val direction = if (abs(dx) > abs(dy)) (if (dx > 0) Key.RIGHT else Key.LEFT) else (if (dy > 0) Key.DOWN else Key.UP)
                            vm.press(direction)
                            addRipple(change.position)
                            anchor = change.position
                            moved = true
                            val position = change.position
                            repeating = vm.keyHold.later(scope) {
                                delay(Gestures.Touch.REPEAT_AFTER_MS)
                                vm.repeatStarted()
                                var interval = Gestures.Touch.REPEAT_START_MS
                                while (true) {
                                    vm.press(direction, haptic = false)
                                    addRipple(position)
                                    delay(interval)
                                    interval = (interval - Gestures.Touch.REPEAT_STEP_MS).coerceAtLeast(Gestures.Touch.REPEAT_MIN_MS)
                                }
                            }
                        }
                    }
                    timer.cancel()
                    repeating?.cancel()
                    val held = holding
                    if (held != null) {
                        vm.keyHold.longEnded()
                        vm.hold(held, false)
                    } else if (!moved) {
                        vm.press(key)
                        addRipple(start, strong = true)
                    }
                }
            },
    ) {
        ripples.forEach { RippleView(it) }
    }
}

/**
 * As setas e o OK, como num comando físico. Manter uma seta repete-a, cada vez mais depressa; manter o OK é o OK longo.
 */
@Composable
private fun Dpad(vm: RemoteViewModel, ready: Boolean, largest: Dp) {
    // A tecla acesa e o brilho dela: acende ao tocar e apaga devagar ao largar, nunca antes de LIT_MIN_MS (num toque
    // rápido, só enquanto o dedo estava em cima, mal se via).
    var lit by remember { mutableStateOf<Key?>(null) }
    val glow = remember { Animatable(0f) }
    var fade by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    DisposableEffect(vm.keyHold) { onDispose { vm.keyHold.end() } }
    BoxWithConstraints(Modifier.fillMaxSize().tray(), contentAlignment = Alignment.Center) {
        val room = minOf(maxWidth, maxHeight)
        val side = minOf(room - (if (largest > PHONE_WHEEL) room * 0.12f else 40.dp), largest)
        // On a tablet the arrows and the OK grow with the wheel; a phone's keep their size.
        val scale = (side / PHONE_WHEEL).coerceAtLeast(1f)
        Box(
            Modifier.size(side)
                .alpha(if (ready) 1f else 0.4f)
                .semantics { contentDescription = Strings.arrows; customActions = moveActions(vm) }
                .testTag("dpad")
                .pointerInput(Unit) {
                    fun keyAt(p: Offset): Key? {
                        val half = size.width / 2f
                        val dx = p.x - half
                        val dy = p.y - half
                        val r = hypot(dx, dy)
                        return when {
                            r > half -> null
                            r < half * DPAD_INNER -> Key.CENTER
                            abs(dx) > abs(dy) -> if (dx > 0) Key.RIGHT else Key.LEFT
                            else -> if (dy > 0) Key.DOWN else Key.UP
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val key = keyAt(down.position) ?: return@awaitEachGesture
                        down.consume()
                        val downAt = SystemClock.uptimeMillis()
                        fade?.cancel()
                        lit = key
                        scope.launch { glow.snapTo(1f) }
                        var held = false
                        val timer = vm.keyHold.later(scope) {
                            if (key == Key.CENTER) {
                                delay(Gestures.Dpad.CENTRE_HOLD_MS)
                                held = true
                                vm.hold(Key.CENTER, true)
                                vm.keyHold.longStarted(Key.CENTER) { vm.hold(it, false) }
                            } else {
                                delay(Gestures.Dpad.REPEAT_AFTER_MS)
                                held = true
                                vm.repeatStarted()
                                var interval = Gestures.Dpad.REPEAT_START_MS
                                while (true) {
                                    vm.press(key, haptic = false)
                                    delay(interval)
                                    interval = (interval - Gestures.Dpad.REPEAT_STEP_MS).coerceAtLeast(Gestures.Dpad.REPEAT_MIN_MS)
                                }
                            }
                        }
                        waitForUpOrCancellation()
                        timer.cancel()
                        if (!held) {
                            vm.press(key)
                        } else if (key == Key.CENTER) {
                            vm.keyHold.longEnded()
                            vm.hold(Key.CENTER, false)
                        }
                        fade = scope.launch {
                            delay((LIT_MIN_MS - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(0))
                            glow.animateTo(0f, tween(LIT_FADE_MS))
                            lit = null
                        }
                    }
                },
        ) {
            val wheelFill = Theme.wheelFill
            val okFill = Theme.surfaceHigh
            val litColor = Theme.text
            val wheelLine = WHEEL_LINE
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val inner = radius * DPAD_INNER
                val line = 1.5.dp.toPx()
                drawCircle(wheelFill, radius)
                val sector = when (lit) {
                    Key.RIGHT -> -45f
                    Key.DOWN -> 45f
                    Key.LEFT -> 135f
                    Key.UP -> 225f
                    else -> null
                }
                if (sector != null) {
                    // Só o anel: o OK é transparente e não pode acender com a seta.
                    val hole = Path().apply { addOval(Rect(center, inner)) }
                    clipPath(hole, ClipOp.Difference) { drawArc(litColor.copy(alpha = 0.14f * glow.value), sector, 90f, useCenter = true) }
                }
                for (angle in listOf(45.0, 135.0, 225.0, 315.0)) {
                    val a = Math.toRadians(angle)
                    val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                    drawLine(wheelLine, center + dir * inner, center + dir * radius, strokeWidth = line)
                }
                drawCircle(okFill, inner)
                if (lit == Key.CENTER) drawCircle(litColor.copy(alpha = 0.10f * glow.value), inner)
                drawCircle(wheelLine, inner, style = Stroke(line))
                drawCircle(wheelLine, radius - line / 2, style = Stroke(line))
            }
            val edge = side * 0.07f
            val arrow = Modifier.size(34.dp * scale)
            Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Theme.text, modifier = Modifier.align(Alignment.TopCenter).padding(top = edge).then(arrow))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Theme.text, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = edge).then(arrow))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = Theme.text, modifier = Modifier.align(Alignment.CenterStart).padding(start = edge).then(arrow))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.text, modifier = Modifier.align(Alignment.CenterEnd).padding(end = edge).then(arrow))
            Text("OK", color = Theme.text, fontSize = 22.sp * scale, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, modifier = Modifier.align(Alignment.Center))
        }
    }
}

/**
 * O TalkBack não faz os gestos da superfície nem das setas (U10): as mesmas teclas como ações (cima, baixo, esquerda,
 * direita e escolher), no menu de ações dele.
 */
private fun moveActions(vm: RemoteViewModel) = listOf(
    Strings.moveUp to Key.UP, Strings.moveDown to Key.DOWN, Strings.moveLeft to Key.LEFT, Strings.moveRight to Key.RIGHT,
    Strings.select to Key.CENTER,
).map { (label, key) -> CustomAccessibilityAction(label) { vm.press(key); true } }

private const val DPAD_INNER = Gestures.Dpad.OK_RADIUS
private const val LIT_MIN_MS = Gestures.Dpad.LIT_MIN_MS
private const val LIT_FADE_MS = Gestures.Dpad.FADE_MS

/** O contorno da roda e as divisões entre as setas. */
private val WHEEL_LINE get() = Theme.wheel

/** O círculo que se expande e desvanece onde se tocou. */
@Composable
private fun RippleView(ripple: Ripple) {
    val progress = remember(ripple.id) { Animatable(0f) }
    LaunchedEffect(ripple.id) { progress.animateTo(1f, tween(450)) }
    val size = 96.dp
    val half = with(LocalDensity.current) { (size / 2).toPx() }
    val scale = 0.35f + 0.9f * progress.value
    Box(
        Modifier
            .offset { IntOffset((ripple.point.x - half).roundToInt(), (ripple.point.y - half).roundToInt()) }
            .size(size)
            .alpha(1f - progress.value)
            .padding(((1 - scale) * size.value / 2).coerceAtLeast(0f).dp)
            .clip(CircleShape)
            .background(Theme.text.copy(alpha = if (ripple.strong) 0.16f else 0.10f))
            .border(0.dp, Color.Transparent, CircleShape),
    )
}
