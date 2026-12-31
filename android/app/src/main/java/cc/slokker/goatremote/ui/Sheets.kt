package cc.slokker.goatremote.ui

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import cc.slokker.goatremote.data.ReportGate
import cc.slokker.goatremote.data.YouTubeSearch
import cc.slokker.goatremote.data.homeAddresses
import cc.slokker.goatremote.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.automirrored.rounded.Notes
import cc.slokker.goatremote.ThemeChoice
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.slokker.goatremote.L
import cc.slokker.goatremote.Lf
import cc.slokker.goatremote.Strings
import cc.slokker.goatremote.RemoteViewModel
import cc.slokker.goatremote.data.AppCatalog
import cc.slokker.goatremote.data.FoundTv
import cc.slokker.goatremote.data.GoatTvChannels
import cc.slokker.goatremote.data.TvChannel
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.Key

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoatSheet(onDismiss: () -> Unit, skipPartial: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartial),
        shape = Corners.Sheet,
        containerColor = Theme.surface,
        contentColor = Theme.text,
        content = content,
    )
}

@Composable
internal fun SheetTitle(title: String) {
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
}

@Composable
internal fun Section(title: String) {
    Text(title.uppercase(java.util.Locale.getDefault()), color = Theme.faint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp,
        modifier = Modifier.padding(start = 2.dp, top = 14.dp, bottom = 6.dp))
}

/** O logótipo de um canal do GoatTV (vem da TV), ou um símbolo enquanto não vem. */
@Composable
internal fun ChannelLogo(vm: RemoteViewModel, channel: TvChannel, width: Dp, height: Dp, background: Color = Theme.surfaceHigh) {
    val logo = rememberImage(vm.channelLogoUrl(channel), GoatTvChannels.MAX_LOGO_BYTES, GoatTvChannels.LOGO_SIDE)
    Box(Modifier.size(width, height).clip(Corners.Plate).background(background), contentAlignment = Alignment.Center) {
        if (logo != null) {
            Image(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp).testTag("logo"))
        } else {
            Icon(Icons.Rounded.LiveTv, null, tint = Theme.dim, modifier = Modifier.size(20.dp))
        }
    }
}

/** Um símbolo num quadrado com a cor dele, como nas Definições do GoatTV. */
@Composable
private fun IconTile(icon: ImageVector, tint: Color) {
    Box(Modifier.size(38.dp).clip(Corners.Plate).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

private fun tvIcon(kind: TvKind) = if (kind == TvKind.APPLE) Icons.Rounded.LiveTv else Icons.Rounded.Tv

/** Escrever no campo de texto aberto na TV (aparece sozinho quando a TV abre um). */
@Composable
fun KeyboardSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    // Cada letra vai logo para a TV; no YouTube o Enviar abre a pesquisa com o texto daqui (ver searchesYouTube).
    val youtube = remember { vm.searchesYouTube }
    // O cursor no fim do que já está na TV: é aí que a TV escreve. Se a TV não diz o que lá está, começa vazio.
    var field by remember {
        val known = if (vm.state.textShared) vm.state.textValue else ""
        mutableStateOf(TextFieldValue(known, TextRange(known.length)))
    }
    val focus = remember { FocusRequester() }
    remember { vm.startTyping(youtube) }
    fun send() {
        when {
            !youtube -> vm.press(Key.ENTER)
            // Sem texto não há pesquisa; o OK carregaria numa tecla qualquer do ecrã.
            field.text.isNotBlank() -> vm.searchYouTube(field.text)
        }
        onDismiss()
    }
    GoatSheet(onDismiss, skipPartial = true) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(if (youtube) "YouTube" else vm.state.textLabel ?: Strings.typeOnTheTv, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            // A TV pergunta que app abre o link (ex. com o Downloader): as letras esperam pela escolha.
            if (youtube && vm.state.currentApp == YouTubeSearch.CHOOSER) {
                Spacer(Modifier.height(6.dp))
                Text(Strings.pickYouTubeOnTheTv, fontSize = 14.sp, color = Theme.accent, modifier = Modifier.testTag("pick-youtube"))
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = field,
                onValueChange = {
                    if (it.text != field.text) vm.type(it.text)
                    field = it
                },
                placeholder = { Text(Strings.searchPassword) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                shape = Corners.Field,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Theme.accent, unfocusedBorderColor = Theme.faint),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("keyboard-field"),
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    field = TextFieldValue("")
                    vm.type("")
                }, enabled = field.text.isNotEmpty()) { Text(Strings.clear) }
                Spacer(Modifier.weight(1f))
                Button(onClick = ::send, colors = ButtonDefaults.buttonColors(containerColor = Theme.accent), modifier = Modifier.testTag("send-text")) {
                    Text(Strings.send)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * Abrir apps. Com o GoatLauncher na TV: as instaladas, com os banners dela. Sem ele, só as que já se viu abertas
 * nesta TV (nunca uma lista inventada de apps que a TV pode não ter).
 */
@Composable
fun AppsSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    GoatSheet(onDismiss) {
        SheetTitle("Apps")
        AppsGrid(vm, 2, PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp), onLaunched = onDismiss)
    }
}

/** The apps themselves: in their sheet on a phone, in a tab on a tablet (which stays open, so it asks again after a reconnection). */
@Composable
internal fun AppsGrid(
    vm: RemoteViewModel,
    columns: Int,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    onLaunched: () -> Unit = {},
) {
    LaunchedEffect(vm.current?.id, vm.status == RemoteViewModel.Status.Connected) { vm.refreshApps() }
    LazyVerticalGrid(
        modifier = modifier.testTag("apps-grid"),
        state = state,
        columns = GridCells.Fixed(columns),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (vm.installedApps.isEmpty()) {
            if (vm.recentApps.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Section(Strings.openedOnThisTv) }
                items(vm.recentApps) { pkg ->
                    val known = AppCatalog.app(pkg)
                    AppTile(vm, TvApp(pkg, AppCatalog.name(pkg), color = known?.let { "#%06X".format(it.color) }), remoteImage = false, onLaunched)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 4.dp).fillMaxWidth().card(Corners.Card).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Apps, null, tint = Theme.text, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(Strings.allTheTvsAppsHere, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (vm.recentApps.isEmpty()) {
                            Strings.androidTvsDontShareTheirApp
                        } else {
                            Strings.withGoatlauncherOnTheTvAll
                        },
                        color = Theme.dim, fontSize = 13.sp,
                    )
                }
            }
        } else {
            val byPackage = vm.installedApps.associateBy { it.pkg }
            // Two rows on a phone, one on a tablet.
            val recent = vm.recentApps.mapNotNull { byPackage[it] }.take(if (columns == 2) 4 else columns)
            if (recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Section(Strings.recentlyOpened) }
                items(recent, key = { "r:" + it.pkg }) { AppTile(vm, it, true, onLaunched) }
                item(span = { GridItemSpan(maxLineSpan) }) { Section(Strings.allApps) }
            }
            items(vm.installedApps, key = { it.pkg }) { AppTile(vm, it, true, onLaunched) }
        }
    }
}

@Composable
private fun AppTile(vm: RemoteViewModel, app: TvApp, remoteImage: Boolean, onLaunched: () -> Unit) {
    val shape = Corners.Section
    val tint = app.tint?.let(::hexColor) ?: Theme.surfaceHigh
    // Na cor da app, o texto é branco; sem cor, o do tema.
    val ink = if (app.tint != null) Color.White else Theme.text
    val image = rememberImage(if (remoteImage) vm.iconUrl(app.pkg) else null)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
            .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = 0.6f))))
            .clickable {
                vm.launch(app)
                onLaunched()
            }
            .semantics { contentDescription = app.label }
            .testTag("app:" + app.label),
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null && app.banner -> Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().testTag("image"))
            image != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(image, null, modifier = Modifier.size(46.dp).clip(Corners.Plate).testTag("image"))
                Spacer(Modifier.height(6.dp))
                Text(app.label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Apps, null, tint = ink, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(6.dp))
                Text(app.label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}

/**
 * Os canais do GoatTV: o que está a dar, os favoritos, a pesquisa e os grupos, e a lista. Tocar muda de canal e a folha
 * fica aberta, para fazer zapping.
 */
@Composable
fun ChannelsSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { vm.refreshChannels() }
    // O guia pede-se quando a lista chega e de minuto a minuto; a hora dos programas anda de 30 em 30 segundos.
    val hasList = vm.channels != null
    LaunchedEffect(hasList) {
        while (hasList) {
            vm.refreshGuide()
            kotlinx.coroutines.delay(60_000)
        }
    }
    var clock by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            clock = System.currentTimeMillis()
        }
    }
    var query by remember { mutableStateOf("") }
    /** null: todos; "g:<id>": um grupo; "l:<id>": uma lista de favoritos. */
    var filter by remember { mutableStateOf<String?>(null) }
    val list = vm.channels
    val shown by remember(list) {
        derivedStateOf {
            val q = query.trim()
            val pool = filter?.takeIf { it.startsWith("l:") }?.let { f ->
                val keys = list?.lists?.firstOrNull { it.id == f.substring(2) }?.keys.orEmpty()
                val byKey = list?.channels.orEmpty().associateBy { it.key }
                keys.mapNotNull { byKey[it] }
            } ?: list?.channels.orEmpty().filter { ch -> filter == null || "g:" + ch.group == filter }
            pool.filter { ch -> q.isEmpty() || ch.name.contains(q, ignoreCase = true) || ch.num?.toString()?.startsWith(q) == true }
        }
    }
    val guide = vm.guide
    fun showing(channel: TvChannel) = guide?.items?.get(channel.key)?.showing(clock)
    GoatSheet(onDismiss, skipPartial = true) {
        SheetTitle(Strings.channels)
        // Search and groups stay at the top, so you can type or pick a group straight away; the list scrolls below.
        if (list != null && list.channels.isNotEmpty()) {
            SearchField(query, { query = it.take(100) }, Modifier.padding(horizontal = 18.dp).fillMaxWidth().testTag("channels-search"))
            if (list.groups.isNotEmpty() || list.lists.isNotEmpty()) {
                LazyRow(
                    Modifier.padding(top = 10.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    item { GroupChip(Strings.all, filter == null, "group:*") { filter = null } }
                    // As listas de favoritos primeiro, com a estrela, como no GoatTV (a seguir aos Favoritos).
                    items(list.lists, key = { "l:" + it.id }) { l ->
                        GroupChip("★ " + l.name, filter == "l:" + l.id, "list:" + l.name) { filter = "l:" + l.id }
                    }
                    items(list.groups, key = { "g:" + it.id }) { g -> GroupChip(g.name, filter == "g:" + g.id, "group:" + g.name) { filter = "g:" + g.id } }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        LazyColumn(
            modifier = Modifier.testTag("channels-list"),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp),
        ) {
            vm.playProblem?.let { problem ->
                item(key = "problem") {
                    Text(problem, color = Theme.orange, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp).testTag("channels-problem"))
                }
            }
            if (list == null) {
                item(key = "state") { ChannelsState(vm) }
                return@LazyColumn
            }
            val groupNames = list.groups.associate { it.id to it.name }
            // While searching or in a group, only the matching channels.
            val browsing = query.isBlank() && filter == null
            val current = list.channels.firstOrNull { it.key == list.current }
            if (browsing && current != null) item(key = "c:" + current.key) { NowPlayingRow(vm, current, showing(current), clock) }
            val favorites = list.channels.filter { it.favorite }
            if (browsing && favorites.isNotEmpty()) {
                item(key = "s:fav") { Section(Strings.favourites) }
                itemsIndexed(favorites, key = { _, it -> "f:" + it.key }) { i, it ->
                    ChannelRow(vm, it, it.key == list.current, groupNames[it.group], showing(it), clock, i, favorites.size)
                }
            }
            val heading = when {
                filter == null -> Strings.all
                filter!!.startsWith("l:") -> "★ " + (list.lists.firstOrNull { it.id == filter!!.substring(2) }?.name ?: "")
                else -> groupNames[filter!!.substring(2)] ?: Strings.all
            }
            item(key = "s:all") { Section(heading) }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (list.channels.isEmpty()) Strings.thereAreNoChannelsInGoattvs
                        else Strings.noChannelsFound,
                        color = Theme.dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            itemsIndexed(shown, key = { _, it -> "l:" + it.key }) { i, it ->
                ChannelRow(vm, it, it.key == list.current, groupNames[it.group], showing(it), clock, i, shown.size)
            }
            if (list.truncated) {
                item(key = "truncated") {
                    Text(Strings.theListIsTooLongOnly,
                        color = Theme.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
        }
    }
}

/** The channel search: a flat field in the card colour, like the rest of the sheet. */
@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        textStyle = androidx.compose.ui.text.TextStyle(color = Theme.text, fontSize = 16.sp, fontFamily = GoatFont),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Theme.accent),
        modifier = modifier,
        decorationBox = { field ->
            Row(
                Modifier.height(44.dp).clip(Corners.Field).background(Theme.card).padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Theme.dim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(Strings.searchChannels, color = Theme.faint, fontSize = 16.sp, maxLines = 1)
                    field()
                }
            }
        },
    )
}

/** Sem lista: a carregar, o GoatTV fechado (com "Abrir o GoatTV" se der para o abrir daqui) ou uma falha. */
@Composable
private fun ChannelsState(vm: RemoteViewModel) {
    Column(Modifier.fillMaxWidth().card(Corners.Card).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            vm.openingGoatTv || vm.channelsStatus == RemoteViewModel.ChannelsStatus.UNKNOWN ->
                CircularProgressIndicator(color = Theme.dim, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            vm.channelsStatus == RemoteViewModel.ChannelsStatus.CLOSED -> {
                val app = vm.goatTvApp
                if (app != null) {
                    Text(Strings.goattvIsntOpenOnTheTv, color = Theme.dim, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = vm::openGoatTv, colors = ButtonDefaults.buttonColors(containerColor = Theme.accent),
                        modifier = Modifier.testTag("open-goattv")) {
                        Text(Strings.openGoattv)
                    }
                } else {
                    Text(vm.goatTvClosedLine(), color = Theme.dim, fontSize = 14.sp, modifier = Modifier.testTag("goattv-closed"))
                }
            }
            else -> {
                Text(Strings.couldntGetTheChannelsFromGoattv, color = Theme.dim, fontSize = 14.sp)
                TextButton(onClick = vm::refreshChannels) { Text(Strings.tryAgain) }
            }
        }
    }
}

@Composable
private fun GroupChip(title: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.height(32.dp).clip(Corners.Half)
            .background(if (selected) Theme.primary else Theme.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .semantics { this.selected = selected }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = if (selected) Theme.onPrimary else Theme.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What's on the TV, in its own panel at the top of the list: tap to play it again. */
@Composable
private fun NowPlayingRow(vm: RemoteViewModel, channel: TvChannel, programme: cc.slokker.goatremote.data.Programme?, now: Long) {
    Row(
        Modifier.fillMaxWidth().clip(Corners.Section).background(Theme.card)
            .clickable { vm.play(channel) }
            .padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)
            .semantics { contentDescription = channel.name }
            .testTag("channel:" + channel.name),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(vm, channel, 48.dp, 34.dp, Theme.surfaceHigh)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(Strings.nowPlaying + (channel.num?.let { " · $it" } ?: ""), color = Theme.accent, fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(channel.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (programme != null) {
                val left = ((programme.endMs - now) / 60_000 + 1).toInt().coerceAtLeast(1)
                Text(programme.title + " · " + Lf("{0} min left", "faltam {0} min", left), color = Theme.dim, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Rounded.PlayArrow, null, tint = Theme.accent, modifier = Modifier.size(22.dp))
    }
}

/** One channel in a flat panel: rows [index] of [count] share it, with a line between them after the logo. */
@Composable
private fun ChannelRow(
    vm: RemoteViewModel,
    channel: TvChannel,
    current: Boolean,
    group: String?,
    programme: cc.slokker.goatremote.data.Programme?,
    now: Long,
    index: Int,
    count: Int,
) {
    val top = if (index == 0) Corners.Section.topStart else CornerSize(0.dp)
    val bottom = if (index == count - 1) Corners.Section.bottomStart else CornerSize(0.dp)
    val line = Theme.line
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(Theme.card)
            .drawBehind {
                if (index > 0) drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(88.dp.toPx(), 0f),
                    size = androidx.compose.ui.geometry.Size(size.width - 88.dp.toPx(), 1.dp.toPx()))
            }
            .clickable { vm.play(channel) }
            .padding(start = 6.dp, end = 14.dp, top = 9.dp, bottom = 9.dp)
            .semantics { contentDescription = channel.name }
            .testTag("channel:" + channel.name),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(channel.num?.toString() ?: "", color = Theme.faint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            textAlign = TextAlign.Center, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(26.dp))
        Spacer(Modifier.width(6.dp))
        ChannelLogo(vm, channel, 44.dp, 32.dp, Theme.surfaceHigh)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(channel.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (current) Theme.accent else Theme.text)
            // Com guia, o programa que está a dar e quanto já passou; sem guia, o grupo.
            if (programme != null) {
                Text(programme.title, color = Theme.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("programme:" + channel.name))
                Box(Modifier.padding(top = 5.dp).width(110.dp).height(3.dp).clip(Corners.Half).background(Theme.line)) {
                    Box(Modifier.fillMaxWidth(programme.progress(now)).height(3.dp).background(Theme.accent))
                }
            } else if (group != null) {
                Text(group, color = Theme.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (current) Icon(Icons.Rounded.PlayArrow, null, tint = Theme.accent, modifier = Modifier.size(20.dp))
        else if (channel.favorite) Icon(Icons.Rounded.Star, null, tint = Theme.favorite, modifier = Modifier.size(18.dp))
    }
}

/** As teclas que não cabem no comando e as opções, cada uma no seu separador. */
@Composable
fun MoreSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    var diagnostics by remember { mutableStateOf(false) }
    var tvPanel by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    if (diagnostics) DiagnosticsSheet { diagnostics = false }
    if (tvPanel) TvPanelSheet(vm) { tvPanel = false }
    GoatSheet(onDismiss, skipPartial = true) {
        // No title: the tabs say what is here.
        Spacer(Modifier.height(4.dp))
        Segmented(listOf(Strings.keys to "tab:keys", Strings.options to "tab:options"), tab, { tab = it },
            Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(44.dp), fill = true)
        Spacer(Modifier.height(12.dp))
        if (tab == 0) {
            Column(
                Modifier.padding(start = 18.dp, end = 18.dp, bottom = 24.dp).fillMaxWidth().card(Corners.Section).padding(8.dp)
                    .testTag("more-keys"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (row in moreKeys(vm).chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (key in row) MoreKey(key, Modifier.weight(1f).heightIn(min = 68.dp))
                    }
                }
            }
        } else {
            Column(
                Modifier.padding(horizontal = 18.dp).verticalScroll(rememberScrollState()).testTag("more-grid"),
            ) {
                OptionsList(vm, Modifier.fillMaxWidth().card(Corners.Section).padding(horizontal = 14.dp),
                    onTvPanel = { tvPanel = true }, onDiagnostics = { diagnostics = true })
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * The options: in More on a phone, in the Settings tab on a tablet. There the numbers have their own tab, so the option
 * that shows them on the pad is left out. [sides]: the pad and the panel are side by side, and can switch.
 */
@Composable
internal fun OptionsList(vm: RemoteViewModel, modifier: Modifier, tablet: Boolean = false, sides: Boolean = false, onTvPanel: () -> Unit,
    onDiagnostics: () -> Unit) {
    val context = LocalContext.current
    Column(modifier) {
        if (vm.tvHasLauncher) {
            TvPanelRow({ OptionIcon(Icons.Rounded.Tv, Theme.accent) }, onTvPanel)
            HorizontalDivider(color = Theme.line)
        }
        if (vm.canVibrate) {
            Option(Icons.Rounded.Vibration, Theme.green, Strings.vibration, null, vm.haptics, vm::changeHaptics)
            HorizontalDivider(color = Theme.line)
        }
        Option(Icons.Rounded.VolumeUp, Theme.accent2, Strings.phoneVolumeButtons, Strings.changeTheTvsVolumeWhileThe,
            vm.volumeButtons, vm::changeVolumeButtons)
        HorizontalDivider(color = Theme.line)
        // Number keys only for an Android TV: an Apple TV has no number keys.
        if (vm.numberKeysApply && !tablet) {
            Option(Icons.Rounded.Dialpad, Theme.orange, Strings.numberKeys, Strings.showTheNumberPadOn, vm.numberKeys, vm::changeNumberKeys,
                tag = "opt:numberKeys")
            HorizontalDivider(color = Theme.line)
        }
        Option(Icons.Rounded.Subtitles, Theme.teal, Strings.keyNames, Strings.showTheNamesUnderTheKeys, vm.keyNames, vm::changeKeyNames,
            tag = "opt:keyNames")
        HorizontalDivider(color = Theme.line)
        if (sides) {
            Option(Icons.Rounded.SwapHoriz, Theme.orange, Strings.switchSides, Strings.moveTheArrowsToTheOther, vm.switchSides, vm::changeSwitchSides,
                tag = "opt:switchSides")
            HorizontalDivider(color = Theme.line)
        }
        // Where there's no room for both, the choices go under the name.
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("opt:theme"), verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OptionIcon(Icons.Rounded.Contrast, Theme.dim)
                Text(Strings.theme, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            val choices = ThemeChoice.entries
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Segmented(
                    listOf(Strings.themeSystem to "theme:system", Strings.themeDark to "theme:dark", Strings.themeLight to "theme:light"),
                    choices.indexOf(vm.theme), { vm.changeTheme(choices[it]) }, Modifier.height(36.dp),
                )
            }
        }
        HorizontalDivider(color = Theme.line)
        UpdateRow { OptionIcon(Icons.Rounded.Download, Theme.accent) }
        HorizontalDivider(color = Theme.line)
        LinkRow(Icons.AutoMirrored.Rounded.Notes, Strings.diagnostics, Strings.whatTheAppDidToSend, "opt:diagnostics", onDiagnostics)
        HorizontalDivider(color = Theme.line)
        // A política de privacidade abre no browser do telemóvel (a app não tem conta).
        LinkRow(Icons.Rounded.Shield, Strings.privacyPolicy, Strings.whatTheAppKeepsAndSends, "opt:privacy") {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
                .onFailure { DebugLog.add("Privacy policy: no browser ($it)") }
        }
    }
}

/** A key of the Keys tab. On a tablet the keyboard and the channels can be among them. */
internal class PanelKey(val icon: ImageVector, val title: String, val tag: String, val onHold: ((Boolean) -> Unit)? = null, val onTap: () -> Unit)

internal fun moreKeys(vm: RemoteViewModel): List<PanelKey> = MORE_KEYS.map { (key, icon, title) ->
    PanelKey(icon, title(), "key:" + key.id, { vm.hold(key, it) }) { vm.press(key) }
}

/** As teclas do separador Teclas, quatro por linha. */
private val MORE_KEYS: List<Triple<Key, ImageVector, () -> String>> = listOf(
    Triple(Key.VOLUME_DOWN, Icons.Rounded.VolumeDown) { Strings.volDown },
    Triple(Key.VOLUME_UP, Icons.Rounded.VolumeUp) { Strings.volUp },
    Triple(Key.CHANNEL_DOWN, Icons.Rounded.KeyboardDoubleArrowDown) { Strings.channelDown },
    Triple(Key.CHANNEL_UP, Icons.Rounded.KeyboardDoubleArrowUp) { Strings.channelUp },
    Triple(Key.SEARCH, Icons.Rounded.Search) { Strings.search },
    Triple(Key.MENU, Icons.Rounded.Menu) { "Menu" },
    Triple(Key.GUIDE, Icons.Rounded.ListAlt) { Strings.guide },
    Triple(Key.INFO, Icons.Rounded.Info) { "Info" },
    Triple(Key.CAPTIONS, Icons.Rounded.ClosedCaption) { Strings.subtitles },
    Triple(Key.AUDIO_TRACK, Icons.Rounded.GraphicEq) { Strings.audio },
    Triple(Key.LAST_CHANNEL, Icons.Rounded.History) { Strings.lastCh },
    Triple(Key.INPUT, Icons.Rounded.Input) { Strings.input },
    Triple(Key.SETTINGS, Icons.Rounded.Settings) { Strings.settings },
    Triple(Key.STOP, Icons.Rounded.Stop) { "Stop" },
    Triple(Key.PREVIOUS, Icons.Rounded.SkipPrevious) { Strings.previous },
    Triple(Key.NEXT, Icons.Rounded.SkipNext) { Strings.next },
)

/** O símbolo de uma opção, num quadrado da cor dele. */
@Composable
internal fun OptionIcon(icon: ImageVector, tint: Color) {
    Box(
        Modifier.padding(end = 12.dp).size(34.dp).clip(Corners.Plate).background(tint.copy(alpha = if (Theme.dark) 0.16f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp)) }
}

/** Escolher um de poucos: os separadores do Mais ([fill]: ocupam a largura toda) e o tema. */
@Composable
internal fun Segmented(labels: List<Pair<String, String>>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier, fill: Boolean = false) {
    Row(modifier.clip(Corners.Half).background(if (fill) Theme.card else Theme.chip).padding(3.dp)) {
        labels.forEachIndexed { i, (label, tag) ->
            val on = i == selected
            Box(
                (if (fill) Modifier.weight(1f) else Modifier).fillMaxHeight().clip(Corners.Half)
                    .background(if (on) Theme.primary else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = if (fill) 0.dp else 11.dp)
                    .semantics { this.selected = on; role = Role.Tab }
                    .testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Theme.onPrimary else Theme.dim, fontSize = if (fill) 15.sp else 14.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Uma opção que abre outra coisa (o diagnóstico, a política de privacidade). */
@Composable
private fun LinkRow(icon: ImageVector, title: String, detail: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Corners.Row).clickable(onClick = onClick).padding(vertical = 12.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        OptionIcon(icon, Theme.dim)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Theme.dim, fontSize = 12.5.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.dim)
    }
}

/** A política de privacidade do GoatRemote (pública, no site). Igual no iPhone (Sheets.swift). */
private const val PRIVACY_URL = "https://thegoat.systems/privacy"

/** O registo de diagnóstico (DebugLog): enviar para o site, ver, copiar, partilhar ou limpar. */
@Composable
fun DiagnosticsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(DebugLog.text) }
    var message by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmSend by remember { mutableStateOf(false) }
    // No report without Wi-Fi, without a word about what happened, or right after another one (ReportGate).
    val connectivity = remember { context.getSystemService(ConnectivityManager::class.java) }
    var online by remember { mutableStateOf(homeAddresses(connectivity).isNotEmpty()) }
    var sinceSent by remember { mutableStateOf(DebugLog.sinceSent(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            online = withContext(Dispatchers.IO) { homeAddresses(connectivity).isNotEmpty() }
            sinceSent = DebugLog.sinceSent(context)
        }
    }
    val gate = ReportGate.of(online, sinceSent, message)
    // Havia quem enviasse relatórios sem querer: pergunta sempre antes.
    if (confirmSend) {
        ConfirmDialog(
            Strings.sendThisReport,
            Strings.sendThisReportWhy,
            Strings.sendReport,
            onConfirm = {
                sending = true
                scope.launch {
                    result = try {
                        val id = DebugLog.send(context, message, contact)
                        message = ""
                        Lf("Sent. Report {0}.", "Enviado. Relatório {0}.", id)
                    } catch (e: DebugLog.TooManyReports) {
                        Strings.tooManyReportsFromThisNetwork
                    } catch (e: DebugLog.ReportFailed) {
                        Lf("Couldn't send (HTTP {0}). Use Share instead.", "Não deu para enviar (HTTP {0}). Usa Partilhar.", e.status)
                    } catch (e: java.net.UnknownHostException) {
                        // O DNS da rede (filtro no router ou no fornecedor) pode não encontrar o servidor.
                        Strings.thisNetworkCantFindTheGoat
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Lf("Couldn't send: {0}", "Não deu para enviar: {0}", e.message)
                    }
                    text = DebugLog.text
                    sinceSent = DebugLog.sinceSent(context)
                    sending = false
                }
            },
            onDismiss = { confirmSend = false },
            actionColor = Theme.accent,
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            Strings.clearTheDiagnosticsLog,
            Strings.whatTheAppDidSoFar,
            Strings.clear,
            onConfirm = {
                DebugLog.clear()
                text = DebugLog.text
            },
            onDismiss = { confirmClear = false },
        )
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Theme.accent, unfocusedBorderColor = Theme.faint, cursorColor = Theme.accent,
        focusedTextColor = Theme.text, unfocusedTextColor = Theme.text,
    )
    GoatSheet(onDismiss, skipPartial = true) {
        SheetTitle(Strings.diagnostics)
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(
                message, { message = it.take(2000) },
                placeholder = { Text(Strings.whatHappened, color = Theme.dim) },
                minLines = 2, maxLines = 5, shape = Corners.Field, colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("diagnostics:message"),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                contact, { contact = it.take(200) },
                placeholder = { Text(Strings.howCanWeReachYouOptional, color = Theme.dim) },
                singleLine = true, shape = Corners.Field, colors = fieldColors,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { confirmSend = true },
                enabled = !sending && gate == ReportGate.READY,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Theme.accent, contentColor = Color.White,
                    disabledContainerColor = if (sending) Theme.accent else Theme.chip, disabledContentColor = Theme.dim,
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("diagnostics:send"),
            ) {
                if (sending) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                else Text(Strings.sendReport, fontWeight = FontWeight.SemiBold)
            }
            result?.let { Text(it, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp).testTag("diagnostics:result")) }
            val why = when (gate) {
                ReportGate.NO_WIFI -> Strings.notOnWifi
                ReportGate.JUST_SENT -> Strings.youJustSentAReport
                ReportGate.NO_MESSAGE -> Strings.writeWhatHappened
                ReportGate.READY -> null
            }
            if (why != null && !sending) Text(why, color = Theme.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp).testTag("diagnostics:why"))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton({
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "GoatRemote diagnostics")
                        .putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, null))
                }, Modifier.testTag("diagnostics:share")) { Text(Strings.share, color = Theme.text) }
                TextButton({ clipboard.setText(AnnotatedString(text)) }) { Text(Strings.copy, color = Theme.text) }
                TextButton({ confirmClear = true }, Modifier.testTag("diagnostics:clear")) { Text(Strings.clear, color = Theme.dim) }
            }
            Text(Strings.neverIncludesPinsCodesOrKeys, color = Theme.dim, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            SelectionContainer(Modifier.fillMaxWidth()) {
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.testTag("diagnostics:text"))
            }
        }
    }
}

/** [modifier] gives the key its size; [scale] and [shape] are for the bigger keys of a tablet. */
@Composable
internal fun MoreKey(
    key: PanelKey,
    modifier: Modifier,
    scale: Float = 1f,
    shape: Shape = RoundedCornerShape(8.dp),
    padding: PaddingValues = PaddingValues(vertical = 11.dp),
) {
    var pressed by remember { mutableStateOf(false) }
    Column(
        modifier.glass(shape, pressed)
            .pressable(key.onTap, key.onHold) { pressed = it }
            .padding(padding)
            .semantics { contentDescription = key.title }
            .testTag(key.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val icon = 22.dp * scale
        Icon(key.icon, null, tint = Theme.text, modifier = Modifier.centreClock(key.icon, icon).size(icon))
        Spacer(Modifier.height(6.dp * scale))
        Text(key.title, color = Theme.dim, fontSize = 12.sp * scale, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Option(icon: ImageVector, tint: Color, title: String, detail: String?, value: Boolean, onChange: (Boolean) -> Unit, tag: String = title) {
    Row(Modifier.fillMaxWidth().clip(Corners.Row).clickable { onChange(!value) }.padding(vertical = 12.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        OptionIcon(icon, tint)
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (detail != null) Text(detail, color = Theme.dim, fontSize = 12.5.sp)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Theme.accent, checkedThumbColor = Color.White,
            checkedBorderColor = Color.Transparent, uncheckedBorderColor = Color.Transparent, uncheckedTrackColor = Theme.surfacePressed,
            uncheckedThumbColor = if (Theme.dark) Color(0xFFC9CED8) else Color.White))
    }
}

/** As TVs: escolher, juntar, emparelhar outra vez e esquecer. */
@Composable
fun TvsSheet(vm: RemoteViewModel, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val found by vm.finder.found.collectAsState()
    DisposableEffect(Unit) {
        vm.finder.start()
        onDispose { vm.finder.stop() }
    }
    GoatSheet(onDismiss) {
        SheetTitle(Strings.tvs)
        LazyColumn(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp)) {
            item {
                CardColumn {
                    vm.tvs.forEachIndexed { i, tv ->
                        if (i > 0) RowDivider()
                        SavedTvRow(vm, tv, onDismiss)
                    }
                }
            }
            item {
                Text(Strings.tapTheBinToForgetA, color = Theme.faint, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
            }
            val unpaired = found.filter { f -> vm.tvs.none { it.id == f.id } }
            if (unpaired.isNotEmpty()) {
                item { Section(Strings.onThisNetwork) }
                item {
                    CardColumn {
                        unpaired.forEachIndexed { i, tv ->
                            if (i > 0) RowDivider()
                            FoundTvRow(vm, tv)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(14.dp)) }
            item {
                CardColumn {
                    ActionRow(Icons.Rounded.Add, Strings.addATv, onAdd)
                    if (vm.current != null) {
                        RowDivider()
                        ActionRow(Icons.Rounded.Link, Strings.pairThisTvAgain) { vm.repairCurrent() }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardColumn(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().card(Corners.Section), content = content)

@Composable
private fun RowDivider() = HorizontalDivider(color = Theme.line, modifier = Modifier.padding(start = 64.dp))

/** Uma pergunta antes de algo que não se desfaz: [action] a vermelho confirma, Cancelar não faz nada. */
@Composable
fun ConfirmDialog(title: String, text: String?, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, actionColor: Color = Theme.power) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it, color = Theme.dim) } },
        confirmButton = {
            TextButton({ onDismiss(); onConfirm() }, Modifier.testTag("confirm")) { Text(action, color = actionColor) }
        },
        dismissButton = { TextButton(onDismiss) { Text(Strings.cancel, color = Theme.text) } },
        shape = Corners.Floating,
        containerColor = Theme.surface,
        titleContentColor = Theme.text,
        textContentColor = Theme.dim,
    )
}

@Composable
private fun SavedTvRow(vm: RemoteViewModel, tv: SavedTv, onDismiss: () -> Unit) {
    val selected = tv.id == vm.current?.id
    var confirmForget by remember { mutableStateOf(false) }
    if (confirmForget) {
        ConfirmDialog(
            Lf("Forget {0}?", "Esquecer {0}?", tv.name),
            Strings.toUseItAgainYoullHave,
            Strings.forget,
            onConfirm = { vm.forget(tv) },
            onDismiss = { confirmForget = false },
        )
    }
    Row(
        Modifier.fillMaxWidth().clickable {
            vm.select(tv)
            onDismiss()
        }.padding(start = 14.dp, top = 11.dp, bottom = 11.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(tvIcon(tv.kind), if (selected) Theme.green else Theme.accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tv.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle(vm, tv), color = Theme.faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = Theme.accent)
        IconButton(onClick = { confirmForget = true }, Modifier.testTag("forget:" + tv.name)) {
            Icon(Icons.Rounded.Delete, Strings.forget, tint = Theme.faint)
        }
    }
}

private fun subtitle(vm: RemoteViewModel, tv: SavedTv): String {
    if (tv.id != vm.current?.id) return tv.host
    val parts = mutableListOf(tv.host)
    val vendor = vm.state.vendor
    val model = vm.state.model
    if (vendor != null && model != null) parts.add("$vendor $model")
    when (vm.status) {
        RemoteViewModel.Status.Connected -> parts.add(Strings.connected)
        RemoteViewModel.Status.Connecting -> parts.add(Strings.connectingLower)
        else -> Unit
    }
    return parts.joinToString(" · ")
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, Theme.accent)
        Spacer(Modifier.width(12.dp))
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.faint)
    }
}

/** Uma TV encontrada na rede e ainda por emparelhar: tocar emparelha. */
@Composable
private fun FoundTvRow(vm: RemoteViewModel, found: FoundTv) {
    Row(
        Modifier.fillMaxWidth().clickable { vm.startPairing(found) }.padding(horizontal = 14.dp, vertical = 11.dp)
            .testTag("found:" + found.name),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(tvIcon(found.kind), Theme.accent2)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(found.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(found.kind.label, color = Theme.faint, fontSize = 13.sp)
        }
        Text(Strings.pair, color = Theme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(Corners.Half).background(Theme.primary).padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

/** Juntar uma TV, numa folha por cima do comando. */
@Composable
fun AddTvSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    GoatSheet(onDismiss) {
        SheetTitle(Strings.addATv)
        AddTvList(vm, Modifier)
    }
}

/** O ecrã inicial sem TVs: juntar a primeira. */
@Composable
fun AddTvScreen(vm: RemoteViewModel) {
    var diagnostics by remember { mutableStateOf(false) }
    if (diagnostics) DiagnosticsSheet { diagnostics = false }
    // On a tablet the list keeps the width of its sheet, in the middle.
    Column(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 640.dp).padding(top = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.addATv, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            // Antes de haver uma TV não há o Mais: o diagnóstico fica aqui também.
            IconButton({ diagnostics = true }, Modifier.testTag("add:diagnostics")) {
                Icon(Icons.Rounded.BugReport, Strings.diagnostics, tint = Theme.dim)
            }
        }
        Spacer(Modifier.height(12.dp))
        AddTvList(vm, Modifier.weight(1f))
    }
}

/** Escolher uma TV para emparelhar: as que se anunciam na rede, ou um IP escrito à mão. */
@Composable
private fun AddTvList(vm: RemoteViewModel, modifier: Modifier) {
    val found by vm.finder.found.collectAsState()
    val offline by vm.finder.offline.collectAsState()
    var manualIp by remember { mutableStateOf("") }
    // Each "Search again" starts a new round; after 10 s with nothing found, the spinner turns into the tips card.
    var round by remember { mutableIntStateOf(0) }
    var slow by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val ipFocus = remember { FocusRequester() }
    DisposableEffect(Unit) {
        vm.finder.start()
        onDispose { vm.finder.stop() }
    }
    // On Wi-Fi again (offline changes): a search from the start, with its spinner first.
    LaunchedEffect(round, offline) {
        slow = false
        kotlinx.coroutines.delay(NO_TV_HINT_MS)
        slow = true
    }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
        item { Section(Strings.onThisNetwork) }
        if (found.isEmpty() && offline) {
            item {
                Row(Modifier.padding(vertical = 12.dp).testTag("add:no-wifi"), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WifiOff, null, tint = Theme.accent2, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(Strings.notOnWifi, color = Theme.dim)
                }
            }
        } else if (found.isEmpty() && slow) {
            item {
                NoTvFound(
                    onSearchAgain = {
                        vm.finder.stop()
                        vm.finder.start()
                        round++
                    },
                    onTypeIp = {
                        scope.launch {
                            list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1)
                            runCatching { ipFocus.requestFocus() }
                        }
                    },
                )
            }
        } else if (found.isEmpty()) {
            item {
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Theme.dim, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(Strings.lookingForTvsOnThisNetwork, color = Theme.dim)
                }
            }
        }
        if (found.isNotEmpty()) {
            item {
                CardColumn {
                    found.forEachIndexed { i, tv ->
                        if (i > 0) RowDivider()
                        if (vm.tvs.any { it.id == tv.id }) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconTile(tvIcon(tv.kind), Theme.green)
                                Spacer(Modifier.width(12.dp))
                                Text(tv.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(Strings.pairedF, color = Theme.faint, fontSize = 13.sp)
                            }
                        } else {
                            FoundTvRow(vm, tv)
                        }
                    }
                }
            }
        }
        item {
            Text(
                Strings.androidTvGoogleTvShieldSony + " " + Strings.alsoOtherBrands,
                color = Theme.dim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        item { Section(Strings.orByIpAddress) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manualIp,
                    onValueChange = { manualIp = it },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    shape = Corners.Field,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Theme.accent, unfocusedBorderColor = Theme.faint),
                    modifier = Modifier.weight(1f).focusRequester(ipFocus).testTag("manual-ip"),
                )
                Spacer(Modifier.width(10.dp))
                // Só um endereço vai para a TV: um texto colado (o diagnóstico, por exemplo) deixa o botão desligado.
                val ip = cc.slokker.goatremote.data.ManualHost.parse(manualIp)
                TextButton(onClick = { ip?.let { vm.pairAddress(it) } }, enabled = ip != null, modifier = Modifier.testTag("pair-ip")) {
                    Text(Strings.pair)
                }
            }
        }
    }
}

/** How long the Add a TV list waits with nothing found before it shows the tips. */
internal const val NO_TV_HINT_MS = 10_000L

/** No TV has answered for a while: the likely reasons, a new search, and the way to type the IP. The search keeps going. */
@Composable
private fun NoTvFound(onSearchAgain: () -> Unit, onTypeIp: () -> Unit) {
    Column(Modifier.fillMaxWidth().card(Corners.Card).padding(14.dp).testTag("add:no-tv")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OptionIcon(Icons.Rounded.TvOff, Theme.accent2)
            Column {
                Text(Strings.noTvFoundYet, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(Strings.stillLookingOnThisWifi, color = Theme.dim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.line))
        Spacer(Modifier.height(10.dp))
        listOf(Strings.turnTheTvOnSameWifi, Strings.guestWifiKeepsDevicesApart, Strings.orTypeTheTvsIpBelow).forEachIndexed { i, tip ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Box(
                    Modifier.padding(top = 1.dp).size(20.dp).clip(Corners.Half).background(Theme.chip),
                    contentAlignment = Alignment.Center,
                ) { Text("${i + 1}", color = Theme.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(10.dp))
                Text(tip, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HintButton(Strings.searchAgain, primary = false, tag = "add:search-again", onClick = onSearchAgain, modifier = Modifier.weight(1f))
            HintButton(Strings.typeTheIp, primary = true, tag = "add:type-ip", onClick = onTypeIp, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun HintButton(label: String, primary: Boolean, tag: String, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.height(42.dp).clip(Corners.Half).background(if (primary) Theme.primary else Theme.chip)
            .clickable(role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Theme.onPrimary else Theme.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
