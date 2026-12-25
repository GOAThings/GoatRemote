package cc.slokker.goatremote.ui

import cc.slokker.goatremote.data.TvReply
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.slokker.goatremote.Lf
import cc.slokker.goatremote.RemoteViewModel
import cc.slokker.goatremote.Strings
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Asks the TV's GoatLauncher on port 6470 (POST /command/<name>). */
typealias TvAsk = suspend (name: String, args: Map<String, String>) -> TvReply

/** One card of the TV's "Continue watching" row (GoatLauncher "continue"). */
data class ContinueItem(
    val id: String,
    val title: String,
    val subtitle: String?,
    val app: String?,
    val progress: Float?,
    val remainingMin: Long?,
    val image: Boolean,
    val channel: Boolean,
) {
    companion object {
        fun parse(json: JSONObject): List<ContinueItem> {
            val items = json.optJSONArray("items") ?: return emptyList()
            return (0 until items.length()).mapNotNull { i ->
                val o = items.optJSONObject(i) ?: return@mapNotNull null
                ContinueItem(
                    id = o.optString("id").ifEmpty { return@mapNotNull null },
                    title = o.optString("title").ifEmpty { return@mapNotNull null },
                    subtitle = o.optString("subtitle").ifEmpty { null },
                    app = o.optString("app").ifEmpty { null },
                    progress = if (o.has("progress")) o.optDouble("progress").toFloat().coerceIn(0f, 1f) else null,
                    remainingMin = if (o.has("remaining_min")) o.optLong("remaining_min") else null,
                    image = o.optBoolean("image"),
                    channel = o.optBoolean("channel"),
                )
            }
        }
    }
}

/** What the TV says about itself (GoatLauncher "status"). */
data class TvStatus(
    val app: String?,
    val label: String?,
    val channel: String?,
    val programme: String?,
    val previousApp: String?,
    val previousLabel: String?,
    val sleepAt: Long?,
    val pin: Boolean,
) {
    companion object {
        fun parse(o: JSONObject) = TvStatus(
            app = o.optString("app").ifEmpty { null },
            label = o.optString("label").ifEmpty { null },
            channel = o.optString("channel").ifEmpty { null },
            programme = o.optString("programme").ifEmpty { null },
            previousApp = o.optJSONObject("previous")?.optString("app")?.ifEmpty { null },
            previousLabel = o.optJSONObject("previous")?.optString("label")?.ifEmpty { null },
            sleepAt = if (o.has("sleep_at")) o.optLong("sleep_at").takeIf { it > 0 } else null,
            pin = o.optBoolean("pin"),
        )
    }
}

/** Today's screen time and the parental lock (GoatLauncher "family"). */
data class FamilyState(val pin: Boolean, val usedMin: Long, val limitMin: Long?, val lockedNow: Boolean, val timeUp: Boolean) {
    companion object {
        fun parse(o: JSONObject) = FamilyState(
            pin = o.optBoolean("pin"),
            usedMin = o.optLong("used_min"),
            limitMin = if (o.has("limit_min")) o.optLong("limit_min") else null,
            lockedNow = o.optBoolean("locked_now"),
            timeUp = o.optBoolean("time_up"),
        )
    }
}

/** "1 h 20 min", "1 h" or "20 min". */
fun minutesText(min: Long): String = when {
    min >= 60 && min % 60 == 0L -> Lf("{0} h", "{0} h", min / 60)
    min >= 60 -> Lf("{0} h {1} min", "{0} h {1} min", min / 60, min % 60)
    else -> Lf("{0} min", "{0} min", min)
}

/** What a failed ask means for the person. */
fun companionFailure(reason: String): String = when (reason) {
    "tv_offline", "command_expired" -> Strings.theTvDidntAnswer
    "update_launcher", "unknown" -> Strings.updateGoatlauncherOnTheTv
    "no_accessibility" -> Strings.turnOnLauncherAccessibility
    "no_pin" -> Strings.setAParentalCodeFirst
    "locked" -> Strings.itsLockedTheTvAsksForTheCode
    "no_app" -> Strings.noTvAppOpensThisLink
    else -> Strings.couldntDoIt + " ($reason)"
}

/** At home: the page with the TV in use, from Mais. */
@Composable
fun TvPanelSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    GoatSheet(onDismiss, skipPartial = true) {
        SheetTitle(vm.current?.name ?: Strings.onTheTv)
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            TvPanel(ask = { name, args -> vm.askTv(name, args) }, iconUrl = vm::iconUrl, onDone = onDismiss)
        }
    }
}

/**
 * The TV's companion page: what's on (and back to the previous app), the "Continue watching" row, the sleep timer and
 * the family controls. The same at home and away; [iconUrl] (home only) shows the app's icon.
 */
@Composable
fun TvPanel(ask: TvAsk, iconUrl: ((String) -> String?)? = null, onDone: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TvStatus?>(null) }
    var items by remember { mutableStateOf<List<ContinueItem>?>(null) }
    var family by remember { mutableStateOf<FamilyState?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val images = remember { mutableStateMapOf<String, ImageBitmap?>() }

    suspend fun refresh() {
        when (val r = ask("status", emptyMap())) {
            is TvReply.Json -> status = TvStatus.parse(r.value)
            is TvReply.Failed -> message = companionFailure(r.reason)
            else -> Unit
        }
        if (status == null) return
        (ask("continue", emptyMap()) as? TvReply.Json)?.let { items = ContinueItem.parse(it.value) }
        (ask("family", emptyMap()) as? TvReply.Json)?.let { family = FamilyState.parse(it.value) }
    }

    fun act(name: String, args: Map<String, String> = emptyMap(), then: (JSONObject) -> Unit = { }) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            when (val r = ask(name, args)) {
                is TvReply.Json -> then(r.value)
                is TvReply.Failed -> message = companionFailure(r.reason)
                else -> Unit
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        loading = false
    }

    if (loading) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Theme.dim, strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
            Text(Strings.asking, color = Theme.dim, fontSize = 13.sp)
        }
    }
    message?.let { Text(it, color = Theme.power, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp).testTag("tv:message")) }
    val s = status ?: return

    // What's on now, and back to the app before it.
    Row(Modifier.fillMaxWidth().card(Corners.Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = s.app?.let { pkg -> iconUrl?.invoke(pkg) }
        val bitmap = rememberImage(icon)
        if (bitmap != null) {
            Image(bitmap, null, Modifier.width(64.dp).height(36.dp).clip(Corners.Plate), contentScale = ContentScale.Crop)
            Spacer(Modifier.size(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(s.label ?: Strings.homeScreen, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("tv:app"))
            val detail = listOfNotNull(s.channel, s.programme).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = Theme.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    s.previousApp?.let { prev ->
        Spacer(Modifier.height(8.dp))
        OutlinedButton({ act("previous_app") { scope.launch { refresh() } } }, Modifier.fillMaxWidth().testTag("tv:previous"), enabled = !busy) {
            Icon(Icons.AutoMirrored.Rounded.Undo, null, tint = Theme.text, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(Lf("Back to {0}", "Voltar a {0}", s.previousLabel ?: prev), color = Theme.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    // Continue watching.
    Section(Strings.continueWatching)
    val list = items.orEmpty()
    if (list.isEmpty()) Text(Strings.nothingToContinue, color = Theme.dim, fontSize = 14.sp)
    else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("tv:continue")) {
        items(list, key = { it.id }) { item ->
            LaunchedEffect(item.id) {
                if (item.image && !images.containsKey(item.id)) {
                    images[item.id] = null
                    val r = ask("continue_image", mapOf("id" to item.id))
                    if (r is TvReply.Image) images[item.id] = BitmapFactory.decodeByteArray(r.jpeg, 0, r.jpeg.size)?.asImageBitmap()
                }
            }
            Column(Modifier.width(168.dp).clip(CARD_TOUCH).clickable(enabled = !busy) {
                act("open_continue", mapOf("id" to item.id)) { onDone?.invoke() }
            }.testTag("tv:card:${item.title}")) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Corners.Section).background(Theme.surfaceHigh)) {
                    images[item.id]?.let { Image(it, null, Modifier.fillMaxWidth().fillMaxHeight(), contentScale = if (item.channel) ContentScale.Fit else ContentScale.Crop) }
                    item.progress?.let { p ->
                        // In from the edge: the round corner would hide the start of it.
                        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp).fillMaxWidth().height(3.dp)
                            .clip(Corners.Half).background(Color.White.copy(alpha = 0.35f))) {
                            Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(Corners.Half).background(Theme.accent))
                        }
                    }
                }
                Text(item.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                val line = item.subtitle ?: item.remainingMin?.let { Lf("{0} min left", "faltam {0} min", it) } ?: item.app
                line?.let { Text(it, color = Theme.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }

    // Sleep timer.
    Section(Strings.sleepTimer)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 30, 60, 90).forEach { minutes ->
            val chosen = if (minutes == 0) s.sleepAt == null else false
            OutlinedButton({
                act("sleep_timer", mapOf("minutes" to minutes.toString())) { json ->
                    status = s.copy(sleepAt = if (json.has("sleep_at")) json.optLong("sleep_at") else null)
                }
            }, Modifier.weight(1f).testTag("tv:sleep:$minutes"), enabled = !busy,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
                Text(if (minutes == 0) Strings.timerOff else minutesText(minutes.toLong()), fontSize = 13.sp, maxLines = 1,
                    color = if (chosen) Theme.accent else Theme.text)
            }
        }
    }
    s.sleepAt?.let { at ->
        Text(Lf("The TV sleeps at {0}", "A TV adormece às {0}", clockText(at)), color = Theme.accent, fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp).testTag("tv:sleepsAt"))
    }

    // Family.
    family?.let { f ->
        Section(Strings.family)
        Column(Modifier.fillMaxWidth().card(Corners.Card).padding(14.dp)) {
            Text(Strings.screenTimeToday, color = Theme.dim, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(minutesText(f.usedMin), fontSize = 22.sp, modifier = Modifier.testTag("tv:screenTime"))
                f.limitMin?.let {
                    Spacer(Modifier.size(8.dp))
                    Text(Lf("Limit {0}", "Limite {0}", minutesText(it)), color = if (f.timeUp) Theme.power else Theme.dim, fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 3.dp))
                }
            }
            if (f.limitMin != null && f.limitMin > 0) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(Corners.Half).background(Theme.line)) {
                    Box(Modifier.fillMaxWidth((f.usedMin.toFloat() / f.limitMin).coerceIn(0f, 1f)).height(4.dp)
                        .background(if (f.timeUp) Theme.power else Theme.accent))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            !f.pin -> Text(Strings.setAParentalCodeFirst, color = Theme.dim, fontSize = 13.sp)
            f.lockedNow -> Text(Strings.tvLocked, color = Theme.dim, fontSize = 13.sp, modifier = Modifier.testTag("tv:locked"))
            else -> OutlinedButton({ act("lock_now") { family = f.copy(lockedNow = true) } }, Modifier.fillMaxWidth().testTag("tv:lock"), enabled = !busy) {
                Icon(Icons.Rounded.Lock, null, tint = Theme.power, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(Strings.lockTheTvNow, color = Theme.power)
            }
        }
    }
}

/** A row in Mais that opens the TV page (only for TVs that have, or may have, GoatLauncher). */
@Composable
fun TvPanelRow(leading: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Corners.Row).clickable(onClick = onClick).padding(vertical = 12.dp).testTag("opt:tv"),
        verticalAlignment = Alignment.CenterVertically) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(Strings.onTheTv, fontSize = 16.sp)
            Text(Strings.onTheTvWhy, color = Theme.dim, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.dim)
    }
}

/** What lights up of a card: round like its picture on top, straight below so that no text is cut. */
private val CARD_TOUCH = RoundedCornerShape(Corners.Section.topStart, Corners.Section.topEnd, CornerSize(0.dp), CornerSize(0.dp))

private fun clockText(ms: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))
