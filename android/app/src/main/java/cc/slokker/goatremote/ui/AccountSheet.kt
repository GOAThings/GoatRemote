package cc.slokker.goatremote.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.slokker.goatremote.AccountModel
import cc.slokker.goatremote.AwayReply
import cc.slokker.goatremote.AwayTv
import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.RemoteViewModel
import cc.slokker.goatremote.Strings
import cc.slokker.goatremote.data.GoatTvChannels
import cc.slokker.goatremote.data.TvChannel
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A linha da conta em Mais: o estado e, ao tocar, a folha da conta. */
@Composable
fun AccountRow(vm: RemoteViewModel) {
    var open by remember { mutableStateOf(false) }
    if (open) AccountSheet(vm) { open = false }
    val account = vm.account
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 12.dp).testTag("opt:account"),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(Strings.account, fontSize = 16.sp)
            Text(if (account.signedIn) account.email ?: Strings.sharedTvs else Strings.notSignedIn, color = Theme.dim, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.dim)
    }
}

@Composable
fun AccountSheet(vm: RemoteViewModel, onDismiss: () -> Unit) {
    val account = vm.account
    val context = LocalContext.current
    var away by remember { mutableStateOf<AwayTv?>(null) }
    var confirmOut by remember { mutableStateOf(false) }
    away?.let { tv -> AwaySheet(account, tv) { away = null } }
    if (confirmOut) ConfirmDialog(Strings.signOut + "?", Strings.signOutWhy, Strings.signOut, onConfirm = account::signOut,
        onDismiss = { confirmOut = false })
    GoatSheet({ account.cancelSignIn(); onDismiss() }) {
        SheetTitle(Strings.account)
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            val pending = account.pending
            when {
                account.signedIn -> {
                    Text(account.email ?: "", fontSize = 16.sp, modifier = Modifier.testTag("account:email"))
                    Text(Strings.sharedTvs, color = Theme.dim, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Section(Strings.awayFromHome)
                    Text(Strings.awayWhy, color = Theme.dim, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    if (account.awayTvs.isEmpty()) Text(Strings.noAwayTvs, color = Theme.dim, fontSize = 14.sp)
                    else Column(Modifier.fillMaxWidth().card(RoundedCornerShape(16.dp)).padding(horizontal = 16.dp)) {
                        account.awayTvs.forEachIndexed { i, tv ->
                            if (i > 0) HorizontalDivider(color = Theme.line)
                            Row(Modifier.fillMaxWidth().clickable { away = tv }.padding(vertical = 12.dp).testTag("away:${tv.name}"),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(if (tv.online) Color(0xFF4CD964) else Theme.dim, CircleShape))
                                Spacer(Modifier.size(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tv.name, fontSize = 16.sp)
                                    Text(if (tv.online) Strings.online else Strings.offline, color = Theme.dim, fontSize = 13.sp)
                                }
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Theme.dim)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    OutlinedButton({ confirmOut = true }, Modifier.fillMaxWidth().testTag("account:signout")) {
                        Text(Strings.signOut, color = Theme.power)
                    }
                }
                pending != null -> {
                    Text(Strings.enterThisCode, color = Theme.dim, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(pending.code, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.align(Alignment.CenterHorizontally).testTag("account:code"))
                    Spacer(Modifier.height(16.dp))
                    Button({
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pending.url))) }
                            .onFailure { DebugLog.add("Account: no browser ($it)") }
                    }, Modifier.fillMaxWidth().testTag("account:open"), colors = ButtonDefaults.buttonColors(containerColor = Theme.accent)) {
                        Text(Strings.openTheWebsite)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Theme.dim, strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(Strings.waitingForApproval, color = Theme.dim, fontSize = 13.sp)
                    }
                    TextButton(account::cancelSignIn) { Text(Strings.cancel, color = Theme.text) }
                }
                else -> {
                    Text(Strings.accountWhy, fontSize = 15.sp)
                    account.problem?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = Theme.power, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Button({ account.signIn(vm.deviceName) }, Modifier.fillMaxWidth().testTag("account:signin"),
                        colors = ButtonDefaults.buttonColors(containerColor = Theme.accent)) {
                        Text(Strings.signIn)
                    }
                }
            }
        }
    }
}

/** Uma TV fora de casa: o que está a dar, os canais do GoatTV, a imagem do ecrã e desligar. */
@Composable
private fun AwaySheet(account: AccountModel, tv: AwayTv, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf<String?>(null) }
    var image by remember { mutableStateOf<ByteArray?>(null) }
    var channels by remember { mutableStateOf<List<TvChannel>?>(null) }
    fun ask(name: String, args: JSONObject? = null, onJson: (JSONObject) -> Unit = { text = describe(it) }) {
        if (busy) return
        busy = true
        text = null
        scope.launch {
            when (val reply = account.ask(tv.id, name, args)) {
                is AwayReply.Json -> onJson(reply.value)
                is AwayReply.Image -> { image = reply.jpeg; channels = null }
                is AwayReply.Failed -> text = failure(reply.reason)
            }
            busy = false
        }
    }
    GoatSheet(onDismiss, skipPartial = true) {
        SheetTitle(tv.name)
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            // The same page as at home (what's on, continue watching, sleep timer, family), through the account.
            TvPanel(ask = { name, args ->
                account.ask(tv.id, name, if (args.isEmpty()) null else JSONObject(args as Map<*, *>))
            })
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Strings.whatsOn to { ask("status") },
                    Strings.channels to {
                        ask("channels") { json ->
                            channels = runCatching { GoatTvChannels.parse(json.toString()).channels }.getOrNull()
                            image = null
                            if (channels.isNullOrEmpty()) text = failure("no_goattv")
                        }
                    },
                    Strings.screenshot to { ask("screenshot") },
                    Strings.turnOff to { ask("sleep") { text = Strings.done } },
                ).forEach { (title, action) ->
                    OutlinedButton(action, Modifier.weight(1f).testTag("away:$title"), enabled = !busy,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
                        Text(title, fontSize = 12.sp, maxLines = 2, color = Theme.text)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Theme.dim, strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text(Strings.asking, color = Theme.dim, fontSize = 13.sp)
            }
            text?.let { Text(it, fontSize = 15.sp, modifier = Modifier.testTag("away:text")) }
            image?.let { bytes ->
                val bitmap = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                if (bitmap != null) Image(bitmap, null, Modifier.fillMaxWidth().padding(top = 8.dp), contentScale = ContentScale.FillWidth)
            }
            channels?.takeIf { it.isNotEmpty() }?.let { list ->
                Column(Modifier.fillMaxWidth()) {
                    list.forEach { channel ->
                        Row(Modifier.fillMaxWidth().clickable { ask("play", JSONObject().put("key", channel.key)) { text = Strings.done } }
                            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(channel.num?.toString() ?: "", color = Theme.dim, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
                            Text(channel.name, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

/** O que a TV respondeu a "status": a app à frente e, no GoatTV, o canal e o programa. */
private fun describe(json: JSONObject): String {
    val parts = listOfNotNull(
        json.optString("label").ifEmpty { json.optString("app").ifEmpty { null } },
        json.optString("channel").ifEmpty { null },
        json.optString("programme").ifEmpty { null },
    )
    return parts.joinToString(" · ").ifEmpty { Strings.done }
}

private fun failure(reason: String): String = when (reason) {
    "tv_offline", "command_expired" -> Strings.theTvDidntAnswer
    "no_goattv" -> Strings.noGoatTvOnThisTv
    // O launcher só manda o ecrã inicial (como o site): com uma app à frente, protetor ou TV bloqueada recusa.
    "app", "screensaver", "locked" -> Strings.onlyTheHomeScreen
    "offline" -> Strings.couldntReachTheGoatAccount
    else -> Strings.couldntDoIt + " ($reason)"
}
